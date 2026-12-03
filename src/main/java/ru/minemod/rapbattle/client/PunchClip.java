package ru.minemod.rapbattle.client;

import com.mojang.blaze3d.audio.OggAudioStream;
import java.io.IOException;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import ru.minemod.rapbattle.BossRhythm;
import ru.minemod.rapbattle.audio.VoiceMeter;

final class PunchClip {
    record Span(String text, int fromMs, int toMs) {}
    record Cut(int round, int from, int to) {} // PCM frame indices, ending exclusive.
    private PunchClip() {}

    static Optional<Cut> locate(int round, String quote, String verse, int frames, List<Span> spans) {
        if (quote.isBlank() || !verse.contains(quote) || frames <= 0) return Optional.empty();
        StringBuilder text = new StringBuilder();
        var starts = new ArrayList<Integer>();
        for (var span : spans) {
            if (!text.isEmpty()) text.append(' ');
            starts.add(text.length());
            text.append(span.text().strip());
        }
        int index = text.indexOf(quote);
        if (index >= 0) {
            int first = 0, last = 0;
            for (int i = 1; i < starts.size(); i++) {
                if (starts.get(i) <= index) first = i;
                if (starts.get(i) < index + quote.length()) last = i;
            }
            int from = Math.max(0, spans.get(first).fromMs() * 16 - 6400);
            int to = Math.min(frames, spans.get(last).toMs() * 16 + 7200);
            if (from < to) return Optional.of(new Cut(round, from, to));
        }
        return Optional.of(new Cut(round, 0, frames));
    }

    static byte[] mix(byte[] pcm, Cut cut, String track, int bpm, int firstBeat, String boss) throws IOException {
        int count = cut.to() - cut.from();
        if (cut.from() < 0 || count <= 0 || cut.to() > pcm.length / 2 || !track.matches("[a-z0-9_-]+"))
            throw new IOException("Invalid clip");
        try (var file = PunchClip.class.getResourceAsStream("/assets/rapbattle/sounds/stage/" + track + ".ogg")) {
            if (file == null) throw new IOException("Beat unavailable");
            try (var stream = new OggAudioStream(file)) {
                var format = stream.getFormat();
                int channels = format.getChannels(), rate = (int)format.getSampleRate();
                long first = Math.round((firstBeat * 60.0 / bpm + cut.from() / 16000.0) * rate);
                byte[] mixed = new byte[count * 2];
                long base = 0;
                int output = 0;
                while (output < count) {
                    var bytes = stream.read(65536).order(ByteOrder.nativeOrder());
                    int available = bytes.remaining() / (2 * channels);
                    if (available == 0) throw new IOException("Beat ended before the clip");
                    for (; output < count; output++) {
                        long source = first + (long)output * rate / VoiceMeter.RATE;
                        if (source >= base + available) break;
                        int pos = (int)(source - base) * 2 * channels, sum = 0;
                        for (int c = 0; c < channels; c++) sum += bytes.getShort(pos + 2*c);
                        int idx = (cut.from() + output) * 2;
                        short voice = (short)((pcm[idx] & 255) | pcm[idx+1] << 8);
                        int beat = (int)((cut.from() + output) * (double)bpm / (16000 * 60));
                        double gain = BossRhythm.silent(boss, cut.round()+1, beat) ? 0 : .30;
                        int value = Math.max(-32768, Math.min(32767, (int)(voice * .92 + gain * sum / channels)));
                        mixed[2*output] = (byte)value;
                        mixed[2*output+1] = (byte)(value >> 8);
                    }
                    base += available;
                }
                return VoiceInput.wave(mixed);
            }
        }
    }
}
