package ru.minemod.rapbattle;

import com.google.gson.Gson;

import java.io.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

public final class OnlineArchive {
    public static final int MAX_FILE = 4_600_000;
    private static final Gson JSON = new Gson();

    public record Entry(
            UUID id,
            long date,
            UUID hostId,
            UUID guestId,
            String host,
            String guest,
            OnlineNetwork.Options options,
            int bpm,
            int winner,
            String reason,
            List<String> cues,
            List<String> words, String quote) {
        public Entry(UUID id,long date,UUID hostId,UUID guestId,String host,String guest,OnlineNetwork.Options options,
                     int bpm,int winner,String reason,List<String> cues,List<String> words) {
            this(id,date,hostId,guestId,host,guest,options,bpm,winner,reason,cues,words,"");
        }

        public int punchTurn() {
            if (quote == null || quote.isBlank() || quote.length() > 160) return -1;
            for (int i = 0; i < words.size(); i++) if (words.get(i).contains(quote)) return i;
            return -1;
        }

        public boolean participant(UUID player) {
            return player.equals(hostId) || player.equals(guestId);
        }

        public String name(int seat) {
            return seat == 0 ? host : guest;
        }
    }

    public record Replay(Entry entry, List<byte[]> waves) {}

    public static Path directory(Path game) {
        return game.resolve("rapbattle-recordings").resolve("online");
    }

    public static int turnBytes(int bpm) {
        return 2 * (int) Math.round(16000 * 16 * 60.0 / bpm);
    }

    static byte[] encode(Entry entry, byte[][] pcm) throws IOException {
        var bytes = new ByteArrayOutputStream();
        try (var zip = new ZipOutputStream(bytes)) {
            add(zip, "duel.json", JSON.toJson(entry).getBytes(StandardCharsets.UTF_8));
            for (int i = 0; i < pcm.length; i++) {
                byte[] audio = pcm[i];
                if (audio == null) continue;
                var wav = ByteBuffer.allocate(44 + audio.length).order(ByteOrder.LITTLE_ENDIAN);
                wav.putInt(0x46464952)
                        .putInt(36 + audio.length)
                        .putInt(0x45564157)
                        .putInt(0x20746d66);
                wav.putInt(16).putShort((short) 1).putShort((short) 1).putInt(16000).putInt(32000);
                wav.putShort((short) 2)
                        .putShort((short) 16)
                        .putInt(0x61746164)
                        .putInt(audio.length)
                        .put(audio);
                add(zip, "turn-" + (i + 1) + ".wav", wav.array());
            }
        }
        return bytes.toByteArray();
    }

    private static void add(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }

    public static void store(Path dir, UUID id, byte[] data) throws IOException {
        if (data.length > MAX_FILE) throw new IOException("Oversized recording");
        Files.createDirectories(dir);
        Path temp = Files.createTempFile(dir, "duel-", ".tmp");
        try {
            Files.write(temp, data);
            try (var zip = new ZipFile(temp.toFile())) {
                if (!header(zip).id().equals(id)) throw new IOException("Wrong duel ID");
            }
            try {
                Files.move(
                        temp,
                        dir.resolve(id + ".zip"),
                        StandardCopyOption.REPLACE_EXISTING,
                        StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temp, dir.resolve(id + ".zip"), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static byte[] read(ZipFile zip, String name, int maximum) throws IOException {
        var file = zip.getEntry(name);
        if (file == null) return new byte[0];
        if (file.getSize() < 0 || file.getSize() > maximum)
            throw new IOException("Invalid entry size");
        try (var in = zip.getInputStream(file)) {
            return in.readNBytes((int) file.getSize());
        }
    }

    private static Entry header(ZipFile zip) throws IOException {
        var e =
                JSON.fromJson(
                        new String(read(zip, "duel.json", 32000), StandardCharsets.UTF_8),
                        Entry.class);
        if (e == null
                || e.id == null
                || e.hostId == null
                || e.guestId == null
                || e.options == null
                || !e.options.valid()
                || e.bpm < 70
                || e.bpm > 210
                || e.cues.size() != e.options.rounds() * 8
                || e.words.size() != e.options.rounds() * 2)
            throw new IOException("Invalid duel metadata");
        return e;
    }

    public static List<Entry> list(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return List.of();
        var result = new ArrayList<Entry>();
        try (var paths = Files.newDirectoryStream(dir, "*.zip")) {
            for (var p : paths)
                try (var zip = new ZipFile(p.toFile())) {
                    var e = header(zip);
                    if (p.getFileName().toString().equals(e.id() + ".zip")) result.add(e);
                } catch (RuntimeException | IOException ignored) {
                    /* Skip damaged files. */
                }
        }
        result.sort(Comparator.comparingLong(Entry::date).reversed());
        return result;
    }

    public static Entry inspect(Path dir, UUID id) throws IOException {
        try (var zip = new ZipFile(dir.resolve(id + ".zip").toFile())) {
            return header(zip);
        }
    }

    public static Replay open(Path dir, UUID id) throws IOException {
        try (var zip = new ZipFile(dir.resolve(id + ".zip").toFile())) {
            var entry = header(zip);
            var waves = new ArrayList<byte[]>();
            for (int i = 0; i < entry.options.rounds() * 2; i++)
                waves.add(read(zip, "turn-" + (i + 1) + ".wav", turnBytes(entry.bpm()) + 44));
            return new Replay(entry, List.copyOf(waves));
        }
    }

    private OnlineArchive() {}
}
