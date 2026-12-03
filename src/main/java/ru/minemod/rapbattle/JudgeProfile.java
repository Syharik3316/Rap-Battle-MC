package ru.minemod.rapbattle;

import java.net.URI;
import java.util.Locale;

public record JudgeProfile(Mode mode, Connection connection, String endpoint, String model, String keyEnv) {
    public enum Mode {
        FAST("Быстрый", 15),
        BALANCED("Баланс", 35),
        ACCURATE("Точный", 55),
        RULES("Резервный", 0);

        private final String label;
        private final int timeout;

        Mode(String label, int timeout) {
            this.label = label;
            this.timeout = timeout;
        }

        public String label() { return label; }
        public int timeout() { return timeout; }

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
}
