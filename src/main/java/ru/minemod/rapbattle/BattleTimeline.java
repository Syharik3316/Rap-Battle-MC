package ru.minemod.rapbattle;

import java.util.UUID;

public final class BattleTimeline {
    public static final int COUNT_IN = 4;
    public static final int MOB_BEATS = 16;
    public static final int LIVE_BEATS = 16;
    public static final int ROUND_BEATS = MOB_BEATS + LIVE_BEATS;
    public static final int MAX_ROUNDS = 5;
    public record Beat(String id, int bpm) {}

    private static final Beat[][] TRACKS = {
        {new Beat("cypher", 90), new Beat("lowkey", 88), new Beat("clash", 92),
            new Beat("lyrics", 81), new Beat("now", 93), new Beat("last_prayer", 89), new Beat("boom_bap_2", 91),
            new Beat("reason", 100), new Beat("lighty", 101), new Beat("crystals", 100), new Beat("lolikkk", 90),
            new Beat("mavrody", 93)},
        {new Beat("bloodless", 136), new Beat("chain", 144),
            new Beat("peace", 140), new Beat("outbreak", 130), new Beat("noah", 135), new Beat("membership", 145),
            new Beat("hope", 137), new Beat("xoi", 132), new Beat("zhoree", 148), new Beat("buckingham", 130),
            new Beat("nothing", 140)},
        {new Beat("runner", 160), new Beat("anxiety", 162),
            new Beat("fly", 170), new Beat("error", 180), new Beat("roblik", 167), new Beat("sotka", 157),
            new Beat("nasha_skazka", 174), new Beat("trill", 175), new Beat("esquire", 156)}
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
            case 4 -> 73;
            case 5 -> 76;
            default -> throw new IllegalArgumentException("Invalid difficulty " + tier);
        };
    }

    public static java.util.List<Beat> tracks(int tier) {
        return java.util.List.of(TRACKS[tier - 1]);
    }

    static Beat select(UUID id, int tier, String preferred) {
        return tracks(tier).stream().filter(beat -> beat.id().equals(preferred)).findFirst().orElseGet(() -> track(id, tier));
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
