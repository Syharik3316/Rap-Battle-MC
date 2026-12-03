package ru.minemod.rapbattle;

public final class BossRhythm {
    private BossRhythm() {}
    // Bit zero is the first beat of the player's sixteen-beat turn.
    public static int targets(String boss, int round) {
        return switch (boss) {
            case "dragon" -> 1 << (round % 3 + 1) * 4;
            case "wither" -> 1 << (round == 1 || round == 3 ? 8 : 12);
            default -> 0;
        };
    }

    public static int returnBeat(String boss, int round) {
        return Integer.numberOfTrailingZeros(targets(boss, round));
    }

    public static int quietStart(String boss, int round) {
        return returnBeat(boss, round) - ("wither".equals(boss) && round >= 3 ? 8 : 4);
    }

    public static double pressure(String boss, int round, double beat) {
        if (targets(boss, round) == 0) return 0;
        int start = quietStart(boss, round);
        int back = returnBeat(boss, round);
        return Math.max(0, Math.min(1, Math.min((beat - start) * 4, (back - beat) * 5)));
    }

    public static double gain(String boss, int round, double beat) {
        return 1 - .86 * pressure(boss, round, beat);
    }

    public static int bonus(String boss, int round, int accents) {
        int targets = targets(boss, round);
        return targets == 0 ? 0 : 12 * Integer.bitCount(accents & targets) / Integer.bitCount(targets);
    }
}
