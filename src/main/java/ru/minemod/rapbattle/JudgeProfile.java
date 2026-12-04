package ru.minemod.rapbattle;

import java.net.URI;
import java.util.Locale;

public record JudgeProfile(Mode mode, Connection connection, String endpoint, String model, String keyEnv, Criticism criticism) {
    public enum Criticism {
        BEGINNER("Простой", "Первый выход к микрофону.",
            "Игрок впервые фристайлит, а моб репетировал сколько хотел. Отдай победу за любую слышимую попытку зачитать или попасть в бит. Проигрыш здесь только за фактическое отсутствие выступления: ни слов, ни попаданий."),
        EASY("Лёгкий", "Достаточно одной понятной шутки.",
            "Слегка сравни куплеты. Одной понятной дразнилки или забавного образа и попытки держать ритм достаточно. Даже корявую рифму засчитай. Поток бессвязных слов и зацикленные междометия проигрывают."),
        STANDARD("Стандарт", "Панч и примерно половина концовок в бит.",
            "У моба готовый текст, игрок сочиняет на месте. Обычно двух удачных концовок из четырёх и связного ответа или одного смешного панча хватает. Особенно меткая импровизация может компенсировать промах."),
        HARD("Сложный", "Важны и ответ сопернику, и подача.",
            "Сравни смысл конкретных строк, ответ на выпад соперника и стабильность ритма по раундам. Выигрывает более остроумный и убедительный сет. Дежурной обзывалки без развития мало."),
        EXTREME("Нереальный", "Даже у босса можно выиграть шуткой.",
            "Суди жёстко. Для победы нужны точные акценты на большей части концовок, оригинальные панчи и развитие шутки по ходу сета. При равной силе побеждает моб. Очень смешной разнос моба ценнее гладкой декламации.");

        private final String label;
        private final String hint;
        private final String rubric;
        Criticism(String label, String hint, String rubric) {
            this.label = label;
            this.hint = hint;
            this.rubric = rubric;
        }
        public String label() { return label; }
        public String hint() { return hint; }
        String rubric() { return rubric; }
        static Criticism read(String value) {
            try { return valueOf(value.toUpperCase(Locale.ROOT)); }
            catch (IllegalArgumentException ignored) { return STANDARD; }
        }
    }

    public enum Mode {
        FAST("Быстрый", 30, 15),
        BALANCED("Баланс", 70, 20),
        ACCURATE("Точный", 110, 30),
        RULES("Резервный", 0, 0);

        private final String label;
        private final int firstRoundSeconds;
        private final int extraRoundSeconds;

        Mode(String label, int firstRoundSeconds, int extraRoundSeconds) {
            this.label = label;
            this.firstRoundSeconds = firstRoundSeconds;
            this.extraRoundSeconds = extraRoundSeconds;
        }

        public String label() { return label; }
        public int timeout(int rounds) {
            return firstRoundSeconds + extraRoundSeconds * (Math.max(1, Math.min(BattleTimeline.MAX_ROUNDS, rounds)) - 1);
        }

        static Mode read(String setting, Mode fallback) {
            try {
                return valueOf(setting.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException ignored) {
                return fallback;
            }
        }
    }

    public enum Connection {
        LOCAL("Локальная ИИ", "openai", "http://127.0.0.1:11434/v1/chat/completions", "qwen2.5:3b"),
        OPENAI("API · OpenAI-совместимый", "openai", "https://api.openai.com/v1/chat/completions", ""),
        ANTHROPIC("API · Anthropic", "anthropic", "https://api.anthropic.com/v1/messages", "");

        private final String label;
        private final String provider;
        private final String endpoint;
        private final String model;

        Connection(String label, String provider, String endpoint, String model) {
            this.label = label;
            this.provider = provider;
            this.endpoint = endpoint;
            this.model = model;
        }

        public String label() { return label; }
        public String provider() { return provider; }
        public String defaultEndpoint() { return endpoint; }
        public String defaultModel() { return model; }
    }

    public URI address() {
        URI uri;
        try {
            uri = URI.create(endpoint.strip());
        } catch (IllegalArgumentException error) {
            throw new IllegalArgumentException("Адрес должен быть полным URL HTTP или HTTPS.");
        }
        if (!("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()))
                || uri.getHost() == null || uri.getRawUserInfo() != null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("Адрес должен быть полным URL HTTP или HTTPS.");
        }
        String path = uri.getRawPath();
        String base = path == null ? "" : path.replaceFirst("/+$", "");
        if (base.isEmpty() || base.endsWith("/v1")) {
            if (base.isEmpty()) base = "/v1";
            String route = connection == Connection.ANTHROPIC ? "/messages" : "/chat/completions";
            return URI.create(uri.getScheme() + "://" + uri.getRawAuthority() + base + route
                + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery()));
        }
        return uri;
    }

    URI transcriptionAddress() {
        if (connection != Connection.OPENAI)
            throw new IllegalArgumentException("Для Whisper выбери OpenAI-совместимый API.");
        URI chat = address();
        String path = chat.getRawPath().replaceFirst("/+$", "");
        String suffix = "/chat/completions";
        if (!path.endsWith(suffix))
            throw new IllegalArgumentException("Для Whisper укажи URL API с /v1 или /chat/completions.");
        return URI.create(chat.getScheme() + "://" + chat.getRawAuthority()
            + path.substring(0, path.length() - suffix.length()) + "/audio/transcriptions"
            + (chat.getRawQuery() == null ? "" : "?" + chat.getRawQuery()));
    }

    boolean fastRemote() {
        return mode == Mode.FAST && connection != Connection.LOCAL;
    }

    boolean glmJson() {
        String name = model.toLowerCase(Locale.ROOT);
        name = name.substring(name.lastIndexOf('/') + 1);
        return connection == Connection.OPENAI && (name.startsWith("glm-5.3") || name.startsWith("glm-5.4"));
    }

    public int verdictTimeout(int rounds) {
        return fastRemote() ? (glmJson() ? 24 : 20) : mode.timeout(rounds);
    }
}
