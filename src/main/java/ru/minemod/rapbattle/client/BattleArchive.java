package ru.minemod.rapbattle.client;

import com.google.gson.Gson;
import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import net.minecraft.client.Minecraft;
import ru.minemod.rapbattle.BattleNetwork.State;
import ru.minemod.rapbattle.BattleTimeline;

final class BattleArchive {
    record Entry(Path path, State state, long recordedAt, double beats, boolean highlight) {}
    record Replay(Entry entry, List<byte[]> audio) {}
    private record Metadata(State state, long recordedAt, double beats) {}

    private static final Gson JSON = new Gson();
    private static final int MAX_WAV = 1_000_000;

    private static Path directory() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("rapbattle-recordings");
    }

    static void save(State state, List<byte[]> recordings, double beats, PunchClip.Cut cut) {
        Path directory = directory();
        long date = Instant.now().toEpochMilli();
        CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(directory);
                Path temp = Files.createTempFile(directory, "recording-", ".tmp");
                try {
                    try (var zip = new ZipOutputStream(Files.newOutputStream(temp))) {
                        if (cut != null) {
                            try {
                                byte[] wav = PunchClip.mix(recordings.get(cut.round()), cut, state.track(), state.bpm(),
                                    20 + 32 * cut.round(), state.boss());
                                add(zip, "punch.wav", wav);
                            } catch (IOException error) { LogUtils.getLogger().warn("Could not mix Rap Battle highlight", error); }
                        }
                        add(zip, "battle.json", JSON.toJson(new Metadata(state, date, beats)).getBytes(StandardCharsets.UTF_8));
                        for (int i = 0; i < recordings.size(); i++) {
                            if (recordings.get(i).length > 0) add(zip, filename(i), VoiceInput.wave(recordings.get(i)));
                        }
                    }
                    Files.move(temp, directory.resolve(date + "-" + state.battleId() + ".zip"), StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(temp);
                }
            } catch (IOException error) {
                LogUtils.getLogger().warn("Could not save Rap Battle recording", error);
            }
        });
    }

    private static void add(ZipOutputStream zip, String name, byte[] payload) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(payload);
        zip.closeEntry();
    }

    private static String filename(int i) { return "round-" + (i + 1) + ".wav"; }

    static List<Entry> list() throws IOException {
        Path directory = directory();
        if (!Files.isDirectory(directory)) return List.of();
        List<Entry> entries = new ArrayList<>();
        try (var files = Files.list(directory)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".zip")).sorted(Comparator.reverseOrder())
                    .toList()) {
                try (var zip = new ZipFile(file.toFile())) {
                    var json = zip.getEntry("battle.json");
                    if (json == null || json.getSize() > 25_000) continue;
                    try (var stream = zip.getInputStream(json)) {
                        var data = JSON.fromJson(new String(stream.readNBytes(25_000), StandardCharsets.UTF_8), Metadata.class);
                        State s = data.state();
                        int rounds = s.prompts().size();
                        if (rounds < 1 || rounds > BattleTimeline.MAX_ROUNDS || s.bpm() < 60 || s.bpm() > 230
                                || s.mobVerses().size() != rounds || s.playerRhymes().size() != rounds
                                || s.mobVerses().stream().anyMatch(verse -> verse.lines().count() != 4)
                                || s.playerRhymes().stream().anyMatch(row -> row.size() != 4)) continue;
                        double end = BattleTimeline.totalBeats(rounds);
                        double beats = data.beats() > 0 && data.beats() <= end ? data.beats() : end;
                        entries.add(new Entry(file, s, data.recordedAt(), beats, zip.getEntry("punch.wav") != null));
                    }
                } catch (IOException | RuntimeException ignored) {
                    // A broken recording should not prevent loading the remaining entries.
                }
            }
        }
        return List.copyOf(entries);
    }

    static byte[] punch(Entry entry) throws IOException {
        try (var zip = new ZipFile(entry.path().toFile())) {
            var file = zip.getEntry("punch.wav");
            if (file == null || file.getSize() < 1 || file.getSize() > MAX_WAV) throw new IOException("Missing clip");
            try (var stream = zip.getInputStream(file)) { return stream.readNBytes(MAX_WAV); }
        }
    }

    static Replay open(Entry entry) throws IOException {
        try (var zip = new ZipFile(entry.path().toFile())) {
            var clips = new ArrayList<byte[]>();
            for (int i = 0; i < entry.state().prompts().size(); i++) {
                ZipEntry audio = zip.getEntry(filename(i));
                if (audio == null || audio.getSize() > MAX_WAV) {
                    clips.add(new byte[0]);
                } else {
                    try (var stream = zip.getInputStream(audio)) {
                        clips.add(stream.readNBytes(MAX_WAV));
                    }
                }
            }
            return new Replay(entry, List.copyOf(clips));
        }
    }
}
