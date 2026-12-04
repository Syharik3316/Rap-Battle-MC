package ru.minemod.rapbattle.client;

import ru.minemod.rapbattle.audio.VoiceMeter;
import ru.minemod.rapbattle.audio.RhymeTiming;

import com.google.gson.JsonParser;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import ru.minemod.rapbattle.BattleTimeline;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.LineUnavailableException;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import ru.minemod.rapbattle.RapSettings;

public final class VoiceInput implements AutoCloseable {
    interface Monitor { void samples(long start, int byteOffset, byte[] pcm); }
    private final Monitor monitor;
    private final String diagnosticDevice;
    private volatile float inputLevel;
    public VoiceInput() { this(null, false); }
    VoiceInput(Monitor monitor) { this(monitor, false); }
    VoiceInput(Monitor monitor, boolean practice) { this(monitor, practice, null); }
    VoiceInput(Monitor monitor, boolean practice, ru.minemod.rapbattle.JudgeTrace trace) {
        this(monitor, practice, trace, null);
    }
    VoiceInput(String diagnosticDevice) { this(null, true, null, diagnosticDevice); }
    private VoiceInput(Monitor monitor, boolean practice, ru.minemod.rapbattle.JudgeTrace trace, String diagnosticDevice) {
        this.monitor = monitor;
        this.practice = practice;
        this.trace = trace;
        this.diagnosticDevice = diagnosticDevice;
        recording = diagnosticDevice != null || (!practice && RapSettings.battleOptions().recording());
    }
    private final boolean recording, practice;
    private final ru.minemod.rapbattle.JudgeTrace trace;
    private static final AudioFormat FORMAT = new AudioFormat(VoiceMeter.RATE, 16, 1, true, false);
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(8)).build();
    public record TakeResult(String transcript, int voice, int rhythm, int rhymeHits) {}
    private static final TakeResult SILENCE = new TakeResult("", 0, 0, 0);
    private final Map<Integer, Take> takes = new HashMap<>();
    private final ExecutorService recognizers = Executors.newFixedThreadPool(3, task -> {
        Thread thread = new Thread(task, "Rap Battle transcription");
        thread.setDaemon(true);
        return thread;
    });
    private final ExecutorService previews = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "Rap Battle live captions");
        thread.setDaemon(true);
        return thread;
    });
    private Future<?> previewJob;
    private Take current;
    private Thread capture;
    private volatile TargetDataLine device;
    private volatile boolean closed;
    private volatile String micStatus = "Микрофон готовится";

    private final class Take {
        final int round;
        final long start;
        final long end;
        final VoiceMeter meter;
        final CompletableFuture<TakeResult> result = new CompletableFuture<>();
        ByteArrayOutputStream pcm;
        byte[] recorded;
        final java.util.List<PunchClip.Span> spans = new java.util.ArrayList<>();
        final boolean transcribe;
        boolean sealed;
        final boolean local;
        final RapSettings.VoiceApi voiceApi;
        final long barNanos;
        boolean captionsRequested;
        long nextPreview;
        String partialVerse = "";
        Take(int round, long start, long end, int bpm) {
            this.round = round;
            this.start = start;
            this.end = end;
            meter = new VoiceMeter(start, end, bpm);
            voiceApi = practice ? null : RapSettings.voiceApi();
            local = !practice && RapSettings.get("voice.mode", "off").equals("local")
                && !RapSettings.get("voice.executable", "").isEmpty()
                && !RapSettings.get("voice.modelPath", "").isEmpty();
            transcribe = local || voiceApi != null;
            if (transcribe || recording) pcm = new ByteArrayOutputStream();
            barNanos = 240_000_000_000L / Math.max(1, bpm);
            nextPreview = start + Math.max(TimeUnit.SECONDS.toNanos(2), barNanos);
        }

        TakeResult acoustic(long now) {
            VoiceMeter.Score score = meter.score(now);
            return new TakeResult("", score.voice(), score.rhythm(), meter.rhymes(now).hits());
        }
    }

    public synchronized void prepare() {
        if (closed || capture != null) return;
        capture = new Thread(this::readMicrophone, "Rap Battle microphone");
        // Java Sound discovers installed mixer providers through the context loader.
        // A Forge module layer can hide providers installed on the game's JVM class path.
        capture.setContextClassLoader(ClassLoader.getSystemClassLoader());
        capture.setDaemon(true);
        capture.start();
    }

    public synchronized void startTake(int round, long startNano, long endNano, int bpm) {
        if (closed || takes.containsKey(round)) return;
        endTake();
        Take take = new Take(round, startNano, endNano, bpm);
        current = take;
        takes.put(round, take);
        prepare();
        long remaining = endNano - System.nanoTime();
        if (remaining <= 0) {
            endTake();
        } else {
            // Finalise even if the device disappears or Minecraft stops rendering frames.
            CompletableFuture.delayedExecutor(remaining + VoiceMeter.FRAME_NS, TimeUnit.NANOSECONDS).execute(() -> {
                synchronized (this) {
                    if (current == take && !closed) endTake();
                }
            });
        }
    }

    public synchronized int cold(int round, long now) {
        Take take = takes.get(round);
        if (take == null || now < take.start) return 0;
        var score = take.meter.score(now);
        var rhymes = take.meter.rhymes(now);
        int delivery = BattleTimeline.delivery(score.voice(), score.rhythm(), rhymes.hits(), rhymes.checked());
        return (int) Math.round(delivery * Math.min(1, (now - take.start) / 650_000_000.0));
    }

    synchronized RhymeTiming.Marks rhymes(int round, long now) {
        Take take = takes.get(round);
        return take == null ? RhymeTiming.Marks.NONE : take.meter.rhymes(now);
    }

    synchronized int beatMask(int round) {
        var t = takes.get(round);
        return t == null ? 0 : t.meter.beatMask();
    }

    synchronized int offsetMillis(int round, int bar) {
        var t = takes.get(round);
        return t == null ? Integer.MAX_VALUE : t.meter.offsetMillis(bar);
    }

    public synchronized float[] levels() {
        return current == null ? new float[VoiceMeter.LEVELS] : current.meter.levels(System.nanoTime());
    }

    public String status() { return micStatus; }
    float inputLevel() { return inputLevel; }

    static java.util.List<String> microphoneNames() {
        Thread thread = Thread.currentThread();
        ClassLoader original = thread.getContextClassLoader();
        try {
            thread.setContextClassLoader(ClassLoader.getSystemClassLoader());
            return java.util.Arrays.stream(AudioSystem.getMixerInfo())
                .filter(info -> AudioSystem.getMixer(info).getTargetLineInfo().length > 0)
                .map(Mixer.Info::getName).distinct().toList();
        } finally {
            thread.setContextClassLoader(original);
        }
    }

    synchronized byte[] finishDiagnosticRecording() {
        endTake();
        var take = takes.remove(1);
        current = null;
        return take == null || take.recorded == null ? new byte[0] : take.recorded;
    }

    /** Words actually recognised in this take. Timing within individual lines is unknown. */
    public synchronized String heardVerse(int round) {
        Take t = takes.get(round);
        if (t == null) return "";
        t.captionsRequested = true;
        TakeResult result = t.result.getNow(null);
        return result != null && !result.transcript().isBlank() ? result.transcript() : t.partialVerse;
    }

    public synchronized CompletableFuture<TakeResult> result(int round) {
        Take t = takes.get(round);
        return t == null ? CompletableFuture.completedFuture(SILENCE) : t.result;
    }

    public synchronized TakeResult acousticResult(int round) {
        Take t = takes.get(round);
        return t == null ? SILENCE : t.acoustic(t.sealed ? t.end : System.nanoTime());
    }

    public synchronized void endTake() {
        Take t = current;
        if (t == null || t.sealed) return;
        t.sealed = true;
        if (previewJob != null) {
            previewJob.cancel(true);
            previewJob = null;
        }
        TakeResult fallback = t.acoustic(t.end);
        if (t.pcm != null) t.recorded = t.pcm.toByteArray();
        if (closed || !t.transcribe || t.pcm == null || !t.meter.canTranscribe()) {
            if (trace != null) trace.info("Выход " + t.round + ": " + (!t.transcribe ? "распознавание выключено" : "недостаточно голоса для распознавания"));
            t.pcm = null;
            t.result.complete(fallback);
            return;
        }
        byte[] pcm = t.recorded;
        t.pcm = null;
        long start = System.nanoTime();
        if (trace != null) trace.info("Выход " + t.round + ": распознавание " + (t.local ? "whisper.cpp" : "API"));
        Future<?> job = recognizers.submit(() -> {
            try {
                byte[] wav = wave(pcm);
                String verse = clean(t.local ? local(wav, false, t.spans) : api(t.voiceApi, wav, t.spans));
                if (t.result.complete(new TakeResult(verse, fallback.voice, fallback.rhythm, fallback.rhymeHits)) && trace != null)
                    trace.info("Выход " + t.round + ": распознан за " + TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start)
                        + " мс, символов " + verse.length());
            } catch (Exception error) {
                if (!closed && micStatus.equals("Микрофон включён")) {
                    micStatus = "Подача учтена · распознавание недоступно";
                }
                if (t.result.complete(fallback) && trace != null) {
                    String status = error instanceof IOException && String.valueOf(error.getMessage()).matches("HTTP [0-9]{3}")
                        ? error.getMessage() : error.getClass().getSimpleName();
                    trace.info("Выход " + t.round + ": распознавание завершилось ошибкой " + status + ", учтена подача");
                }
            }
        });
        CompletableFuture.delayedExecutor(30, TimeUnit.SECONDS).execute(() -> {
            if (t.result.complete(fallback)) {
                if (trace != null) trace.info("Выход " + t.round + ": распознавание превысило 30 с, учтена подача");
                job.cancel(true);
            }
        });
    }

    synchronized PunchClip.Cut highlight(String quote, int rounds) {
        if (quote.isBlank()) return null;
        for (int i = 1; i <= rounds; i++) {
            var t = takes.get(i);
            if (t == null || t.recorded == null) continue;
            var result = t.result.getNow(SILENCE);
            if (result.voice() == 0 || !result.transcript().contains(quote)) continue;
            var cut = PunchClip.locate(i - 1, quote, result.transcript(), t.recorded.length / 2, t.spans);
            if (cut.isPresent()) return cut.get();
        }
        return null;
    }

    boolean recording() { return recording; }

    synchronized java.util.List<byte[]> recordings(int rounds) {
        var result = new java.util.ArrayList<byte[]>(rounds);
        for (int round = 1; round <= rounds; round++) {
            Take take = takes.get(round);
            result.add(take != null && take.recorded != null ? take.recorded : new byte[0]);
        }
        return result;
    }

    // Called with this object's lock. Preview the accumulated audio rather than guessing line boundaries.
    private void preview(Take t, long now) {
        if (!t.local || !t.captionsRequested || now < t.nextPreview || now + TimeUnit.SECONDS.toNanos(1) >= t.end
                || !t.meter.canTranscribe() || (previewJob != null && !previewJob.isDone())) return;
        byte[] prefix = t.pcm.toByteArray();
        t.nextPreview = now + 2 * t.barNanos;
        previewJob = previews.submit(() -> {
            try {
                String verse = clean(local(wave(prefix), true, null));
                synchronized (this) {
                    if (!closed && current == t && !t.sealed && !verse.isBlank()) t.partialVerse = verse;
                }
            } catch (Exception ignored) {
                // The independent final recognition still receives the complete take.
            }
        });
    }

    private static String clean(String text) {
        String verse = text.strip().replaceAll("\\s+", " ");
        return verse.substring(0, Math.min(384, verse.length()));
    }

    static byte[] wave(byte[] pcm) throws IOException {
        try (AudioInputStream audio = new AudioInputStream(new ByteArrayInputStream(pcm), FORMAT, pcm.length / 2);
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            AudioSystem.write(audio, AudioFileFormat.Type.WAVE, bytes);
            return bytes.toByteArray();
        }
    }

    private static TargetDataLine openMicrophone(String selection) throws LineUnavailableException {
        Mixer.Info chosen = null;
        if (!selection.isEmpty()) {
            String filter = selection.toLowerCase(java.util.Locale.ROOT);
            for (Mixer.Info info : AudioSystem.getMixerInfo()) {
                if (info.getName().toLowerCase(java.util.Locale.ROOT).contains(filter)
                        && AudioSystem.getMixer(info).getTargetLineInfo().length > 0) {
                    if (chosen == null) chosen = info;
                    if (info.getName().equalsIgnoreCase(selection)) {
                        chosen = info;
                        break;
                    }
                }
            }
            if (chosen == null) throw new LineUnavailableException("Selected input not found");
        }
        for (int rate : new int[]{VoiceMeter.RATE, 48000, 44100}) {
            for (int channels : new int[]{1, 2}) {
                AudioFormat format = new AudioFormat(rate, 16, channels, true, false);
                TargetDataLine line = null;
                try {
                    line = chosen == null ? AudioSystem.getTargetDataLine(format) : AudioSystem.getTargetDataLine(format, chosen);
                    line.open(format, rate * format.getFrameSize() / 5);
                    return line;
                } catch (IllegalArgumentException | LineUnavailableException unavailable) {
                    if (line != null) line.close();
                }
            }
        }
        throw new LineUnavailableException("PCM input unavailable");
    }

    private void readMicrophone() {
        String selection = diagnosticDevice == null ? RapSettings.get("voice.device", "") : diagnosticDevice;
        try (TargetDataLine line = openMicrophone(selection)) {
            device = line;
            if (closed) return;
            AudioFormat format = line.getFormat();
            int rate = (int) format.getSampleRate();
            int stride = format.getFrameSize();
            byte[] raw = new byte[rate / 50 * stride];
            short[] mono = new short[VoiceMeter.FRAME];
            line.start();
            micStatus = "Микрофон включён";
            while (!closed) {
                if (line.read(raw, 0, raw.length) != raw.length) break;
                if (diagnosticDevice != null) {
                    int peak = 0;
                    for (int pos = 0; pos < raw.length; pos += stride)
                        peak = Math.max(peak, Math.abs(readSample(raw, pos, stride)));
                    inputLevel = Math.max(peak / 32768f, inputLevel * .84f);
                }
                // Account for buffered samples when the capture thread was scheduled late.
                long end = System.nanoTime() - (long) line.available() * 1_000_000_000L / (rate * stride);
                synchronized (this) {
                    Take t = current;
                    long begin = end - VoiceMeter.FRAME_NS;
                    if (t == null || t.sealed || end <= t.start || closed) continue;
                    if (begin < t.end) {
                        int from = boundary(t.start - begin);
                        int to = boundary(t.end - begin);
                        for (int i = from; i < to; i++) {
                            int pos = i * (rate / 50) / VoiceMeter.FRAME * stride;
                            int value = readSample(raw, pos, stride);
                            mono[i] = (short) value;
                            if (t.pcm != null) {
                                t.pcm.write(value);
                                t.pcm.write(value >> 8);
                            }
                        }
                        t.meter.frame(mono, from, to - from, begin + from * 1_000_000_000L / VoiceMeter.RATE);
                        if (monitor != null && to > from) {
                            byte[] frame = new byte[(to - from) * 2];
                            for (int i = from; i < to; i++) {
                                frame[(i - from) * 2] = (byte) mono[i];
                                frame[(i - from) * 2 + 1] = (byte) (mono[i] >> 8);
                            }
                            long sample = Math.round((begin - t.start) * (VoiceMeter.RATE / 1e9)) + from;
                            monitor.samples(t.start, (int) Math.max(0, sample) * 2, frame);
                        }
                        preview(t, end);
                    }
                    if (end >= t.end) endTake();
                }
            }
            if (!closed) micStatus = "Микрофон отключён";
        } catch (RuntimeException | LineUnavailableException error) {
            if (!closed) {
                if (diagnosticDevice != null && "Selected input not found".equals(error.getMessage())) {
                    micStatus = "Выбранный микрофон не найден";
                } else if (diagnosticDevice != null && error instanceof SecurityException) {
                    micStatus = "Нет доступа к микрофону";
                } else {
                    micStatus = "Микрофон недоступен";
                }
                java.util.logging.Logger.getLogger("rapbattle").log(
                        java.util.logging.Level.WARNING, "Could not open Minecraft microphone", error);
            }
        } finally {
            device = null;
            inputLevel = 0;
        }
    }

    private static int readSample(byte[] raw, int pos, int stride) {
        int left = (short) ((raw[pos] & 255) | raw[pos + 1] << 8);
        return stride == 2 ? left : (left + (short) ((raw[pos + 2] & 255) | raw[pos + 3] << 8)) / 2;
    }

    private static int boundary(long delta) {
        if (delta <= 0) return 0;
        if (delta >= VoiceMeter.FRAME_NS) return VoiceMeter.FRAME;
        return (int) ((delta * VoiceMeter.RATE + 999_999_999L) / 1_000_000_000L);
    }

    @Override public void close() {
        TargetDataLine line;
        synchronized (this) {
            if (closed) return;
            closed = true;
            if (capture != null) capture.interrupt();
            for (Take t : takes.values()) {
                if (recording && t.pcm != null && t.recorded == null) t.recorded = t.pcm.toByteArray();
                t.pcm = null;
                t.sealed = true;
                t.result.complete(t.acoustic(t.end));
            }
            recognizers.shutdownNow();
            previews.shutdownNow();
            line = device;
        }
        if (line != null) line.close();
    }

    static String local(byte[] wav, boolean preview, java.util.List<PunchClip.Span> spans) throws Exception {
        Path recording = Files.createTempFile("rapbattle-", ".wav");
        Path result = Path.of(recording + ".txt");
        Process recognizer = null;
        try {
            Files.write(recording, wav);
            ProcessBuilder command = new ProcessBuilder(RapSettings.get("voice.executable", ""), "-m",
                    RapSettings.get("voice.modelPath", ""), "-f", recording.toString(), "-l", "ru",
                    "-otxt", "-of", recording.toString(), "-t", "4");
            if (spans == null) command.command().add("-nt");
            if (spans != null) command.command().addAll(java.util.List.of("-oj", "-ml", "24", "-sow"));
            if (preview) {
                // Whisper uses 50 audio context positions per second. Keep headroom for short phrases.
                int context = Math.max(512, Math.min(1500, wav.length / 640 + 128));
                command.command().addAll(java.util.List.of("-bs", "1", "-bo", "1", "-nf", "-ac", Integer.toString(context)));
            }
            recognizer = command.redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .redirectError(ProcessBuilder.Redirect.DISCARD).start();
            if (!recognizer.waitFor(28, TimeUnit.SECONDS) || recognizer.exitValue() != 0) {
                throw new IOException("whisper.cpp");
            }
            if (spans != null) {
                try {
                    var data = JsonParser.parseString(Files.readString(Path.of(recording + ".json"))).getAsJsonObject();
                    for (var item : data.getAsJsonArray("transcription")) {
                        var s = item.getAsJsonObject();
                        var offsets = s.getAsJsonObject("offsets");
                        spans.add(new PunchClip.Span(s.get("text").getAsString(), offsets.get("from").getAsInt(), offsets.get("to").getAsInt()));
                    }
                } catch (IOException | RuntimeException ignored) { spans.clear(); }
            }
            return Files.readString(result, StandardCharsets.UTF_8);
        } finally {
            if (recognizer != null && recognizer.isAlive()) recognizer.destroyForcibly().onExit().join();
            Files.deleteIfExists(Path.of(recording + ".json"));
            Files.deleteIfExists(result);
            Files.deleteIfExists(recording);
        }
    }

    static String api(RapSettings.VoiceApi access, byte[] wav, java.util.List<PunchClip.Span> spans) throws Exception {
        String boundary = UUID.randomUUID().toString();
        String model = access.model().replaceAll("[\\r\\n]", "");
        String fields = "--" + boundary + "\r\nContent-Disposition: form-data; name=\"model\"\r\n\r\n"
                + model + "\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"language\"\r\n\r\nru\r\n--"
                + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"verse.wav\"\r\n"
                + "Content-Type: audio/wav\r\n\r\n";
        var body = HttpRequest.BodyPublishers.concat(HttpRequest.BodyPublishers.ofString(fields),
            HttpRequest.BodyPublishers.ofByteArray(wav),
            HttpRequest.BodyPublishers.ofString("\r\n--" + boundary + "--\r\n"));
        HttpRequest.Builder request = HttpRequest.newBuilder(access.endpoint())
                .header("Content-Type", "multipart/form-data; boundary=" + boundary).timeout(Duration.ofSeconds(28));
        String key = access.key();
        if (!key.isEmpty()) request.header("Authorization", "Bearer " + key);
        HttpResponse<String> reply = HTTP.send(request.POST(body).build(),
                HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (reply.statusCode() / 100 != 2) throw new VoiceApiFailure(reply.statusCode(), reply.body());
        var data = JsonParser.parseString(reply.body()).getAsJsonObject();
        if (spans != null && data.has("segments") && data.get("segments").isJsonArray()) {
            try {
                for (var item : data.getAsJsonArray("segments")) {
                    var s = item.getAsJsonObject();
                    spans.add(new PunchClip.Span(s.get("text").getAsString(), Math.round(s.get("start").getAsFloat()*1000),
                        Math.round(s.get("end").getAsFloat()*1000)));
                }
            } catch (RuntimeException ignored) { spans.clear(); }
        }
        var text = data.get("text");
        if (text == null || !text.isJsonPrimitive() || !text.getAsJsonPrimitive().isString())
            throw new IllegalStateException("Missing transcription text");
        return text.getAsString();
    }

    static final class VoiceApiFailure extends IOException {
        private final String detail;

        VoiceApiFailure(int status, String body) {
            super("HTTP " + status);
            detail = switch (status) {
                case 400 -> body.contains("model_not_found") ? "модель не найдена у провайдера" : "API отклонил параметры записи";
                case 401, 403 -> "проверь API-ключ и доступ к модели";
                case 404, 405 -> "у провайдера недоступен /audio/transcriptions";
                case 429 -> "лимит запросов или исчерпана квота";
                default -> status >= 500 ? "ошибка на стороне провайдера" : "API отклонил запись";
            };
        }

        String detail() { return getMessage() + " · " + detail; }
    }
}


