package ru.minemod.rapbattle.audio;

/** Counts a voiced onset in the timing window around beat four of each bar. */
public final class RhymeTiming {
    public static final int BARS = 4;
    public static final int BEATS_PER_BAR = 4;
    private static final long CAPTURE_GRACE = 75_000_000L;

    public record Marks(int mask, int checked) {
        public static final Marks NONE = new Marks(0, 0);

        public int hits() { return Integer.bitCount(mask); }
        public boolean hit(int bar) { return (mask & 1 << bar) != 0; }
    }

    private final long start;
    private final double beat;
    private final double window;
    private int hits;
    private final int[] offsets = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MAX_VALUE};

    public int offsetMillis(int bar) { return offsets[bar]; }

    public RhymeTiming(long start, int bpm) {
        this.start = start;
        beat = 60_000_000_000.0 / Math.max(1, bpm);
        window = Math.min(115_000_000, beat * .21);
    }

    public void accent(long now) {
        double elapsed = now - start;
        int bar = (int) Math.round((elapsed / beat - 3) / BEATS_PER_BAR);
        if (bar < 0 || bar >= BARS) return;
        double delta = elapsed - target(bar);
        int millis = (int) Math.round(delta / 1e6);
        if (Math.abs(delta) <= beat / 2 && Math.abs(millis) < Math.abs(offsets[bar])) offsets[bar] = millis;
        if (Math.abs(delta) <= window) hits |= 1 << bar;
    }

    public Marks marks(long now) {
        int checked = 0;
        while (checked < BARS && now - start >= target(checked) + window + CAPTURE_GRACE) checked++;
        return new Marks(hits & ((1 << checked) - 1), checked);
    }

    private double target(int bar) {
        return (3 + BEATS_PER_BAR * bar) * beat;
    }
}
