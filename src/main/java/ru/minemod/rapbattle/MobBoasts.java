package ru.minemod.rapbattle;

import java.util.Map;
import java.util.HashMap;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;

final class MobBoasts {
    private static final Map<String, String> LINES = new HashMap<>();
    static {
        try (var in = new BufferedReader(new InputStreamReader(java.util.Objects.requireNonNull(
                MobBoasts.class.getResourceAsStream("/rapbattle/boasts.tsv")), StandardCharsets.UTF_8))) {
            for (String line : in.lines().toList()) {
                var parts = line.split("\t", 2);
                if (parts.length != 2 || LINES.put(parts[0],parts[1]) != null)
                    throw new IllegalStateException("Invalid boast: " + line);
            }
        } catch (java.io.IOException error) { throw new ExceptionInInitializerError(error); }
    }

    static String line(String id, String name) {
        return LINES.getOrDefault(id, "Запомни имя победителя: " + name + ". На бис будешь?");
    }
    private MobBoasts() {}
}
