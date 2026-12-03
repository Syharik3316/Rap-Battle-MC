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
    private static String sessionKey = "";
    private static String sessionEndpoint = "";
    private static JudgeProfile.Connection sessionConnection;

    record JudgeAccess(JudgeProfile profile, String key) {}

    private static final String DEFAULTS = """
            # В одиночной игре судью можно переключить в настройках мода.
            # rules, openai (Ollama, OpenRouter, LM Studio и совместимые API), anthropic
            # judge.mode: fast, balanced, accurate, rules. Без этой строки режим определяется по judge.provider.
            judge.provider=rules
            judge.endpoint=http://127.0.0.1:11434/v1/chat/completions
            judge.model=qwen2.5:3b
            judge.keyEnv=RAPBATTLE_JUDGE_KEY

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
        sessionKey = "";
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
    }

    public static String get(String key, String fallback) {
        return values.getProperty(key, fallback).strip();
    }

    public record BattleOptions(boolean freestyle, boolean recording, String easy, String medium, String hard) {
        public String track(int tier) {
            return switch (tier) { case 1 -> easy; case 2 -> medium; default -> hard; };
        }
    }

    public static BattleOptions battleOptions() {
        Properties snapshot = values;
        return new BattleOptions(Boolean.parseBoolean(snapshot.getProperty("battle.freestyle", "false")),
            Boolean.parseBoolean(snapshot.getProperty("battle.recording", "false")),
            snapshot.getProperty("battle.track.1", ""), snapshot.getProperty("battle.track.2", ""),
            snapshot.getProperty("battle.track.3", ""));
    }

    public static synchronized void saveBattleOptions(BattleOptions options) throws IOException {
        var edited = new Properties();
        edited.putAll(values);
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
        return new JudgeProfile(mode, connection, endpoint, model, get("judge.keyEnv", "RAPBATTLE_JUDGE_KEY"));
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
        String entered = judgeSessionKey(profile);
        String key = entered.isEmpty() ? secret("judge.keyEnv", "RAPBATTLE_JUDGE_KEY") : entered;
        return new JudgeAccess(profile, key);
    }

    public static synchronized String judgeSessionKey(JudgeProfile profile) {
        return profile.connection() == sessionConnection && profile.endpoint().equals(sessionEndpoint) ? sessionKey : "";
    }

    public static synchronized void saveJudge(JudgeProfile profile, String key) throws IOException {
        if (profile.mode() != JudgeProfile.Mode.RULES) {
            profile.address();
            if (profile.model().isBlank()) throw new IllegalArgumentException("Укажи название модели.");
        }
        if (!profile.keyEnv().isEmpty() && !profile.keyEnv().matches("[A-Za-z_][A-Za-z_0-9]*")) {
            throw new IllegalArgumentException("Укажи имя переменной окружения без пробелов.");
        }
        if (!key.matches("[\\x21-\\x7e]*")) throw new IllegalArgumentException("В API-ключе есть недопустимые символы.");
        var edited = new Properties();
        edited.putAll(values);
        edited.setProperty("judge.mode", profile.mode().name().toLowerCase(java.util.Locale.ROOT));
        edited.setProperty("judge.connection", profile.connection().name().toLowerCase(java.util.Locale.ROOT));
        edited.setProperty("judge.provider", profile.connection().provider());
        edited.setProperty("judge.endpoint", profile.endpoint());
        edited.setProperty("judge.model", profile.model());
        edited.setProperty("judge.keyEnv", profile.keyEnv());
        write(edited);
        sessionKey = key;
        sessionEndpoint = profile.endpoint();
        sessionConnection = profile.connection();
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
