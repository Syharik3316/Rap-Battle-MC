package ru.minemod.rapbattle.client;

import ru.minemod.rapbattle.audio.VoiceMeter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import ru.minemod.rapbattle.RapSettings;

/** Exercises unavailable input, late scheduling and teardown without opening a sound device. */
public final class VoiceInputTest {
    private static void empty(VoiceInput.TakeResult result) {
        if (result.voice() != 0 || result.rhythm() != 0 || !result.transcript().isEmpty()) throw new AssertionError(result);
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("rapbattle-input-test-");
        Path config = dir.resolve("rapbattle.properties");
        Files.writeString(config, "voice.device=nonexistent-mixer-" + UUID.randomUUID());
        RapSettings.load(dir);
        try (VoiceInput input = new VoiceInput()) {
            long now = System.nanoTime();
            input.prepare();
            input.startTake(1, now + 50_000_000L, now + 250_000_000L, 120);
            empty(input.result(1).get(4, TimeUnit.SECONDS));
            if (input.cold(1, System.nanoTime()) != 0 || input.levels().length != VoiceMeter.LEVELS) throw new AssertionError();
            input.startTake(2, now - 2_000_000L, now - 1_000_000L, 120);
            empty(input.result(2).getNow(null));
            input.startTake(3, now + 30_000_000_000L, now + 34_000_000_000L, 120);
            input.close();
            empty(input.result(3).getNow(null));
        } finally {
            Files.deleteIfExists(config);
            Files.deleteIfExists(dir);
        }
        diagnosticRequests();
        System.out.println("Missing-device, elapsed-window, automatic completion and close passed");
    }

    private static void diagnosticRequests() throws Exception {
        var response = new AtomicReference<>("");
        var api = com.sun.net.httpserver.HttpServer.create(new java.net.InetSocketAddress("127.0.0.1", 0), 0);
        api.createContext("/audio/transcriptions", exchange -> {
            try (exchange) {
                String body = new String(exchange.getRequestBody().readAllBytes(), java.nio.charset.StandardCharsets.ISO_8859_1);
                boolean valid = body.contains("RIFF") && body.contains("whisper-large-v3-turbo")
                    && "Bearer fixture".equals(exchange.getRequestHeaders().getFirst("Authorization"));
                String text = response.get();
                String payload = text.equals("missing") ? "{\"error\":{\"code\":\"model_not_found\"}}"
                    : new com.google.gson.Gson().toJson(java.util.Map.of("text", text));
                byte[] bytes = payload.getBytes(java.nio.charset.StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(!valid || text.equals("missing") ? 400 : 200, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
        api.start();
        try {
            var profile = new RapSettings.VoiceApi(java.net.URI.create("http://127.0.0.1:" + api.getAddress().getPort() + "/audio/transcriptions"),
                "whisper-large-v3-turbo", "fixture");
            verify(VoiceDiagnostics.testApi(() -> profile).get(4, TimeUnit.SECONDS).contains("работает"), "Whisper test accepts valid JSON with an empty transcript");
            byte[] pcm = new byte[VoiceMeter.RATE * 2];
            verify(VoiceDiagnostics.transcribe(() -> profile, pcm).join().contains("слишком тихий"), "Mic test distinguishes a silent input");
            for (int i = 1; i < pcm.length; i += 2) pcm[i] = (byte) (i % 4 == 1 ? 8 : -8);
            verify(VoiceDiagnostics.transcribe(() -> profile, pcm).get(4, TimeUnit.SECONDS).contains("не разобрал слова"), "Mic test distinguishes signal with no words");
            response.set("Пробная фраза");
            verify(VoiceDiagnostics.transcribe(() -> profile, pcm).get(4, TimeUnit.SECONDS).contains("Пробная фраза"), "Mic test displays the recognized text");
            response.set("missing");
            verify(VoiceDiagnostics.testApi(() -> profile).get(4, TimeUnit.SECONDS).contains("модель не найдена"), "Whisper model errors explain the cause");
        } finally {
            api.stop(0);
        }
    }

    private static void verify(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
