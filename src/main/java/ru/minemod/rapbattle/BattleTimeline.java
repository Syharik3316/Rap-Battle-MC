package ru.minemod.rapbattle;

import java.util.UUID;

public final class BattleTimeline {
    public static final int COUNT_IN = 4;
    public static final int MOB_BEATS = 16;
    public static final int LIVE_BEATS = 16;
    public static final int ROUND_BEATS = MOB_BEATS + LIVE_BEATS;
    private record Beat(String id, int bpm) {}

    private static final Beat[][] TRACKS = {
        {new Beat("cypher", 90), new Beat("lowkey", 88), new Beat("clash", 92),
            new Beat("lyrics", 81), new Beat("now", 93)},
        {new Beat("bloodless", 136), new Beat("chain", 144),
            new Beat("peace", 140), new Beat("outbreak", 130)},
        {new Beat("runner", 160), new Beat("anxiety", 162),
            new Beat("fly", 170), new Beat("error", 180)}
    };

    private BattleTimeline() {}

    public static int totalBeats(int tier) {
        return COUNT_IN + ROUND_BEATS * tier;
    }

    public static int targetCold(int tier) {
        return switch (tier) {
            case 1 -> 40;
            case 2 -> 55;
            case 3 -> 70;
            default -> throw new IllegalArgumentException("Invalid difficulty " + tier);
        };
    }

    private static Beat track(UUID id, int tier) {
        if (tier < 1 || tier > TRACKS.length) throw new IllegalArgumentException("Invalid difficulty " + tier);
        Beat[] tracks = TRACKS[tier - 1];
        return tracks[Math.floorMod(id.hashCode(), tracks.length)];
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
}
