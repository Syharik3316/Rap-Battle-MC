package ru.minemod.rapbattle;

import java.io.IOException;
import java.io.Reader;
import java.io.Writer;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.StandardCopyOption;
import java.util.Properties;
import java.util.logging.Logger;

public final class RapSettings {
    private static volatile Properties values = new Properties();
    private static Path file;
    private static String savedKey = "";

    record JudgeAccess(JudgeProfile profile, String key) {}
    public record VoiceApi(URI endpoint, String model, String key) {}

    private static final String DEFAULTS = """
            # В одиночной игре судью можно переключить в настройках мода.
            # rules, openai (Ollama, OpenRouter, LM Studio и совместимые API), anthropic
            # judge.mode: fast, balanced, accurate, rules. Без этой строки режим определяется по judge.provider.
            judge.provider=rules
            judge.criticism=standard
            judge.endpoint=http://127.0.0.1:11434/v1/chat/completions
            judge.model=qwen2.5:3b
            judge.keyEnv=RAPBATTLE_JUDGE_KEY
            mastery.tier1=3
            mastery.tier2=4
            mastery.tier3=5
            online.maxRounds=5
            online.inviteSeconds=30
            online.lobbySeconds=120

            # Расшифровка: off, local (whisper.cpp) или api. Ритм оценивается во всех режимах.
            voice.mode=off
            # Часть имени устройства записи. Пустое значение выбирает системный вход.
            voice.device=
            voice.executable=
            voice.modelPath=
            voice.endpoint=
            voice.model=whisper-1
            voice.keyEnv=RAPBATTLE_VOICE_KEY
            """;

    private RapSettings() {}

    public static synchronized void load(Path directory) {
        Properties loaded = new Properties();
        file = directory.resolve("rapbattle.properties");
        try {
            Files.createDirectories(directory);
            if (Files.notExists(file)) Files.writeString(file, DEFAULTS, StandardCharsets.UTF_8);
            try (Reader reader = Files.newBufferedReader(file, StandardCharsets.UTF_8)) {
                loaded.load(reader);
            }
        } catch (IOException | IllegalArgumentException e) {
            Logger.getLogger("rapbattle").warning("Не удалось прочитать rapbattle.properties. Включены стандартные настройки.");
            loaded.clear();
        }
        values = loaded;
        savedKey = "";
        String encoded = get("judge.savedKey", "");
        if (!encoded.isEmpty()) {
            try {
                if (encoded.startsWith("dpapi:") && com.sun.jna.Platform.isWindows()) {
                    byte[] blob = java.util.Base64.getDecoder().decode(encoded.substring(6));
                    savedKey = new String(com.sun.jna.platform.win32.Crypt32Util.cryptUnprotectData(blob), StandardCharsets.UTF_8);
                } else if (encoded.startsWith("local:") && !com.sun.jna.Platform.isWindows()) {
                    savedKey = encoded.substring(6);
                }
            } catch (RuntimeException | LinkageError failure) {
                Logger.getLogger("rapbattle").warning("Не удалось открыть сохранённый ключ судьи для этого пользователя.");
            }
        }
    }

    public static String get(String key, String fallback) {
        return values.getProperty(key, fallback).strip();
    }

    static int limit(String key, int fallback, int min, int max) {
        try { return Math.max(min, Math.min(max, Integer.parseInt(get(key, Integer.toString(fallback))))); }
        catch (NumberFormatException ignored) { return fallback; }
    }

    static synchronized void saveLimit(String name, int value) throws IOException {
        var edited = new Properties();
        edited.putAll(values);
        edited.setProperty(name, Integer.toString(value));
        write(edited);
    }

    public record BattleOptions(boolean freestyle, boolean recording, boolean comebacks, String easy, String medium, String hard) {
        public String track(int tier) {
            return switch (tier) { case 1 -> easy; case 2 -> medium; default -> hard; };
        }
    }

    public static BattleOptions battleOptions() {
        Properties snapshot = values;
        return new BattleOptions(Boolean.parseBoolean(snapshot.getProperty("battle.freestyle", "false")),
            Boolean.parseBoolean(snapshot.getProperty("battle.recording", "false")),
            Boolean.parseBoolean(snapshot.getProperty("battle.comebacks", "true")),
            snapshot.getProperty("battle.track.1", ""), snapshot.getProperty("battle.track.2", ""),
            snapshot.getProperty("battle.track.3", ""));
    }

    public static synchronized void saveBattleOptions(BattleOptions options) throws IOException {
        var edited = new Properties();
        edited.putAll(values);
        edited.setProperty("battle.comebacks", Boolean.toString(options.comebacks()));
        edited.setProperty("battle.freestyle", Boolean.toString(options.freestyle()));
        edited.setProperty("battle.recording", Boolean.toString(options.recording()));
        for (int tier = 1; tier <= 3; tier++) edited.setProperty("battle.track." + tier, options.track(tier));
        write(edited);
    }

    public static String secret(String setting, String fallback) {
        String env = get(setting, fallback);
        return env.isBlank() ? "" : System.getenv().getOrDefault(env, "").strip();
    }

    public static synchronized JudgeProfile judgeProfile() {
        String provider = get("judge.provider", "rules");
        String endpoint = get("judge.endpoint", JudgeProfile.Connection.LOCAL.defaultEndpoint());
        var fallback = provider.equalsIgnoreCase("rules") ? JudgeProfile.Mode.RULES : JudgeProfile.Mode.BALANCED;
        var mode = JudgeProfile.Mode.read(get("judge.mode", ""), fallback);
        var connection = JudgeProfile.Connection.LOCAL;
        if (provider.equalsIgnoreCase("anthropic")) {
            connection = JudgeProfile.Connection.ANTHROPIC;
        } else if (get("judge.connection", "").equalsIgnoreCase("openai")
                || get("judge.connection", "").isEmpty() && !loopback(endpoint)) {
            connection = JudgeProfile.Connection.OPENAI;
        }
        String model = get("judge.model", connection.defaultModel());
        return new JudgeProfile(mode, connection, endpoint, model, get("judge.keyEnv", "RAPBATTLE_JUDGE_KEY"),
            JudgeProfile.Criticism.read(get("judge.criticism", "standard")));
    }

    private static boolean loopback(String endpoint) {
        try {
            String host = URI.create(endpoint).getHost();
            return "localhost".equalsIgnoreCase(host) || "127.0.0.1".equals(host) || "[::1]".equals(host);
        } catch (IllegalArgumentException error) {
            return false;
        }
    }

    static synchronized JudgeAccess judgeAccess() {
        JudgeProfile profile = judgeProfile();
        String entered = savedJudgeKey(profile);
        String key = entered.isEmpty() ? secret("judge.keyEnv", "RAPBATTLE_JUDGE_KEY") : entered;
        return new JudgeAccess(profile, key);
    }

    public static String whisperModel() {
        Properties snapshot = values;
        return "judge-api".equals(snapshot.getProperty("voice.mode", "").strip())
            ? snapshot.getProperty("voice.judgeModel", "").strip() : "";
    }

    public static VoiceApi sharedVoiceApi(JudgeProfile profile, String key, String model) {
        String env = profile.keyEnv();
        if (key.isEmpty() && !env.isBlank()) key = System.getenv().getOrDefault(env, "").strip();
        return new VoiceApi(profile.transcriptionAddress(), model, key);
    }

    public static synchronized void saveMicrophone(String device) throws IOException {
        var edited = new Properties();
        edited.putAll(values);
        edited.setProperty("voice.device", device);
        write(edited);
    }

    public static synchronized VoiceApi voiceApi() {
        try {
            if (get("voice.mode", "off").equals("judge-api")) {
                var access = judgeAccess();
                String model = whisperModel();
                return model.isBlank() ? null : new VoiceApi(access.profile().transcriptionAddress(), model, access.key());
            }
            String endpoint = get("voice.endpoint", "");
            if (get("voice.mode", "off").equals("api") && !endpoint.isEmpty()) {
                return new VoiceApi(URI.create(endpoint), get("voice.model", "whisper-1"),
                    secret("voice.keyEnv", "RAPBATTLE_VOICE_KEY"));
            }
        } catch (IllegalArgumentException invalid) {
            Logger.getLogger("rapbattle").warning("Не удалось прочитать URL распознавания речи.");
        }
        return null;
    }

    public static synchronized String savedJudgeKey(JudgeProfile profile) {
        return get("judge.keyScope", "").equals(keyScope(profile)) ? savedKey : "";
    }

    private static String keyScope(JudgeProfile profile) {
        return profile.connection().name() + " " + profile.endpoint();
    }

    public static synchronized void saveJudge(JudgeProfile profile, String key) throws IOException {
        saveJudge(profile, key, null);
    }

    public static synchronized void saveJudge(JudgeProfile profile, String key, String whisper) throws IOException {
        if (profile.mode() != JudgeProfile.Mode.RULES) {
            profile.address();
            if (profile.model().isBlank()) throw new IllegalArgumentException("Укажи название модели.");
        }
        if (!profile.keyEnv().isEmpty() && !profile.keyEnv().matches("[A-Za-z_][A-Za-z_0-9]*")) {
            throw new IllegalArgumentException("Укажи имя переменной окружения без пробелов.");
        }
        if (!key.matches("[\\x21-\\x7e]*")) throw new IllegalArgumentException("В API-ключе есть недопустимые символы.");
        if (whisper != null && !whisper.isBlank()) profile.transcriptionAddress();
        var edited = new Properties();
        edited.putAll(values);
        if (whisper != null) {
            if (!whisper.isBlank()) {
                edited.setProperty("voice.mode", "judge-api");
                edited.setProperty("voice.judgeModel", whisper.strip());
            } else if (get("voice.mode", "").equals("judge-api")) {
                edited.setProperty("voice.mode", "off");
            }
        }
        edited.setProperty("judge.mode", profile.mode().name().toLowerCase(java.util.Locale.ROOT));
        edited.setProperty("judge.connection", profile.connection().name().toLowerCase(java.util.Locale.ROOT));
        edited.setProperty("judge.provider", profile.connection().provider());
        edited.setProperty("judge.endpoint", profile.endpoint());
        edited.setProperty("judge.model", profile.model());
        edited.setProperty("judge.keyEnv", profile.keyEnv());
        edited.setProperty("judge.criticism", profile.criticism().name().toLowerCase(java.util.Locale.ROOT));
        if (key.isEmpty()) {
            edited.remove("judge.savedKey");
            edited.remove("judge.keyScope");
        } else {
            String encoded;
            if (com.sun.jna.Platform.isWindows()) {
                try {
                    byte[] blob = com.sun.jna.platform.win32.Crypt32Util.cryptProtectData(key.getBytes(StandardCharsets.UTF_8));
                    encoded = "dpapi:" + java.util.Base64.getEncoder().encodeToString(blob);
                } catch (RuntimeException | LinkageError failure) {
                    throw new IOException("Windows не удалось сохранить ключ.", failure);
                }
            } else {
                encoded = "local:" + key;
            }
            edited.setProperty("judge.savedKey", encoded);
            edited.setProperty("judge.keyScope", keyScope(profile));
        }
        write(edited);
        savedKey = key;
    }

    private static void write(Properties edited) throws IOException {
        if (file == null) throw new IOException("Rap Battle settings path unavailable");
        Path temporary = Files.createTempFile(file.getParent(), "rapbattle-", ".properties");
        try {
            try (Writer output = Files.newBufferedWriter(temporary, StandardCharsets.UTF_8)) {
                edited.store(output, "Rap Battle");
            }
            try {
                Files.move(temporary, file, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(temporary, file, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
        values = edited;
    }
}
