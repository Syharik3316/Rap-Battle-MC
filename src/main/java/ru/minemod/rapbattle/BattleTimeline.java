package ru.minemod.rapbattle;

import com.google.gson.Gson;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

public final class BattleTimeline {
    public static final int COUNT_IN = 4;
    public static final int MOB_BEATS = 16;
    public static final int LIVE_BEATS = 16;
    public static final int ROUND_BEATS = MOB_BEATS + LIVE_BEATS;
    public static final int MAX_ROUNDS = 5;
    public record Beat(String id, int bpm) {}

    public record Recording(String id, String artist, String title, int bpm) {
        public String label() { return artist + " — " + title + " · " + bpm + " BPM"; }
        public int tier() { return bpm <= 110 ? 1 : bpm <= 150 ? 2 : 3; }
    }
    public static final List<Recording> CATALOG;
    private static final List<List<Beat>> TRACKS;

    static {
        try (var reader = new InputStreamReader(Objects.requireNonNull(
                BattleTimeline.class.getResourceAsStream("/rapbattle/tracks.json")), StandardCharsets.UTF_8)) {
            CATALOG = List.copyOf(Arrays.asList(new Gson().fromJson(reader, Recording[].class)));
        } catch (java.io.IOException error) {
            throw new ExceptionInInitializerError(error);
        }
        TRACKS = java.util.stream.IntStream.rangeClosed(1, 3).mapToObj(tier -> CATALOG.stream()
            .filter(r -> r.tier() == tier)
            .map(r -> new Beat(r.id(), r.bpm())).toList()).toList();
    }

    private BattleTimeline() {}

    public static int totalBeats(int tier) {
        return COUNT_IN + ROUND_BEATS * tier;
    }

    public static int targetCold(int tier) {
        return switch (tier) {
            case 1 -> 40;
            case 2 -> 55;
            case 3 -> 70;
            case 4 -> 73;
            case 5 -> 76;
            default -> throw new IllegalArgumentException("Invalid difficulty " + tier);
        };
    }

    public static java.util.List<Beat> tracks(int tier) {
        return TRACKS.get(tier - 1);
    }

    static Beat select(UUID id, int tier, String preferred) {
        return tracks(tier).stream().filter(beat -> beat.id().equals(preferred)).findFirst().orElseGet(() -> track(id, tier));
    }

    private static Beat track(UUID id, int tier) {
        if (tier < 1 || tier > TRACKS.size()) throw new IllegalArgumentException("Invalid difficulty " + tier);
        var tracks = tracks(tier);
        return tracks.get(Math.floorMod(id.hashCode(), tracks.size()));
    }

    public static String trackId(UUID id, int tier) {
        return track(id, tier).id();
    }

    public static int bpm(UUID id, int tier) {
        return track(id, tier).bpm();
    }

    public static double beatMillis(UUID id, int tier) {
        return 60000.0 / bpm(id, tier);
    }

    public static int cold(int voice, int rhythm) {
        int coverage = Math.max(0, Math.min(100, voice));
        int timing = Math.max(0, Math.min(100, rhythm));
        return Math.round(coverage * (0.6f + 0.4f * timing / 100f));
    }

    public static int delivery(int voice, int rhythm, int hits, int checked) {
        int base = cold(voice, rhythm);
        float confidence = Math.min(1, Math.max(0, voice) / 55f);
        int change = Math.round(confidence * (6 * hits - 3 * (checked - hits)));
        return Math.max(0, Math.min(100, base + change));
    }

    public static int degrees(int cold) {
        return Math.round(30 - .9f * Math.max(0, Math.min(100, cold)));
    }

    public static int frostAuraDegrees(boolean won, int delivery) {
        int temperature = degrees(delivery);
        return won && temperature <= -15 ? temperature : 0;
    }
}
