package ru.minemod.rapbattle;

public final class BossRhythm {
    private BossRhythm() {}
    // Bit zero is the first beat of the player's sixteen-beat turn.
    public static int targets(String boss, int round) {
        return switch (boss) {
            case "dragon" -> switch (round) {
                case 1 -> 0x2222;
                case 2 -> 0x4242;
                case 3 -> 0x2424;
                case 4 -> 0x4141;
                default -> 0x1248;
            };
            case "wither" -> 1 << (round == 1 || round == 3 ? 8 : 12);
            default -> 0;
        };
    }

    public static boolean silent(String boss, int round, int beat) {
        if (!"wither".equals(boss)) return false;
        int back = Integer.numberOfTrailingZeros(targets(boss, round));
        return beat < back && beat >= back - (round >= 3 ? 8 : 4);
    }

    public static int bonus(String boss, int round, int accents) {
        int targets = targets(boss, round);
        return targets == 0 ? 0 : 12 * Integer.bitCount(accents & targets) / Integer.bitCount(targets);
    }
}
