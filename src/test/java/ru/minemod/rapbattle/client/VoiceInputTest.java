package ru.minemod.rapbattle.client;

import ru.minemod.rapbattle.audio.VoiceMeter;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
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
        System.out.println("Missing-device, elapsed-window, automatic completion and close passed");
    }
}
