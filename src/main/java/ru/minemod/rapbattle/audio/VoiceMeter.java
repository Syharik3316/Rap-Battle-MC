package ru.minemod.rapbattle.audio;

import ru.minemod.rapbattle.BattleTimeline;

/** Analyses 20 ms frames of signed, mono 16 kHz PCM. All times use the same clock as the beat. */
public final class VoiceMeter {
    public static ru.minemod.rapbattle.BattleNetwork.Take assess(byte[] pcm, int bpm, String words) {
        long end = pcm.length * 1_000_000_000L / (RATE * 2L);
        var meter = new VoiceMeter(0, end, bpm);
        short[] frame = new short[FRAME];
        for (int offset = 0; offset < pcm.length; offset += FRAME * 2) {
            int count = Math.min(FRAME, (pcm.length - offset) / 2);
            for (int i = 0; i < count; i++) frame[i] = (short) ((pcm[offset + i*2] & 255) | pcm[offset + i*2 + 1] << 8);
            meter.frame(frame, 0, count, offset * 1_000_000_000L / (RATE * 2L));
        }
        var score = meter.score(end);
        return new ru.minemod.rapbattle.BattleNetwork.Take(score.voice() == 0 ? "" : words, score.voice(), score.rhythm(), meter.rhymes(end).hits());
    }
    public static final int RATE = 16000;
    public static final int FRAME = RATE / 50;
    public static final long FRAME_NS = 20_000_000L;
    public static final int LEVELS = 48;
    public record Score(int voice, int rhythm) {
        public int cold() { return BattleTimeline.cold(voice, rhythm); }
    }

    private final long start;
    private final long end;
    private final double eighth;
    private final RhymeTiming rhymeTiming;
    private final float[] envelope = new float[LEVELS];
    private final long[] levelTimes = new long[LEVELS];
    private double activeSeconds;
    private int accents, beatMask;
    public int beatMask() { return beatMask; }
    private double precision;
    private long articulatedUntil;
    private long lastAccent = Long.MIN_VALUE / 2;
    private double slowRms;
    private double precedingRms;

    public VoiceMeter(long start, long end, int bpm) {
        this.start = start;
        this.end = Math.max(start + 1, end);
        eighth = 30_000_000_000.0 / Math.max(1, bpm);
        rhymeTiming = new RhymeTiming(start, bpm);
    }

    public void frame(short[] samples, int from, int count, long time) {
        if (count < 2) return;
        double mean = 0;
        for (int i = from; i < from + count; i++) mean += samples[i];
        mean /= count;
        double sum = 0;
        int crossings = 0;
        for (int i = from; i < from + count; i++) {
            double sample = samples[i] - mean;
            sum += sample * sample;
            if (i > from && (samples[i - 1] > mean) != (samples[i] > mean)) crossings++;
        }
        double rms = Math.sqrt(sum / count) / 32768.0;
        long bucket = Math.floorDiv(time - start, FRAME_NS);
        int slot = Math.floorMod(bucket, LEVELS);
        envelope[slot] = (float) Math.min(1, Math.sqrt(rms * 3.0));
        levelTimes[slot] = bucket + 1;

        // A stationary hum can have a strong pitch but lacks syllabic changes.
        boolean modulated = rms > slowRms * 1.28 || rms < slowRms * 0.73;
        double zcr = (double) crossings / count;
        boolean plausibleVoice = rms > 0.006 && zcr > 0.005 && zcr < 0.32;
        boolean harmonic = plausibleVoice && periodic(samples, from, count, mean);
        if (harmonic && modulated) articulatedUntil = time + 160_000_000L;
        boolean voiced = plausibleVoice && time < articulatedUntil;
        if (voiced) {
            activeSeconds += (double) count / RATE;
            if (harmonic && rms > Math.max(0.008, slowRms * 1.48)
                    && rms > precedingRms * 1.04 && time - lastAccent > 105_000_000L) {
                double position = (time - start) / eighth;
                double miss = Math.abs(position - Math.rint(position));
                precision += Math.max(0, 1 - miss / 0.42);
                accents++;
                lastAccent = time;
                rhymeTiming.accent(time);
                int nearest = (int) Math.round(position / 2);
                if (nearest >= 0 && nearest < 16 && Math.abs(position / 2 - nearest) <= .21) beatMask |= 1 << nearest;
            }
        }
        slowRms += (rms - slowRms) * 0.16;
        precedingRms = rms;
    }

    // Normalised autocorrelation in the approximate fundamental-frequency range of speech.
    private static boolean periodic(short[] samples, int from, int count, double mean) {
        for (int lag = 34; lag <= Math.min(192, count / 2); lag += 3) {
            double dot = 0, left = 0, right = 0;
            for (int i = from + lag; i < from + count; i += 3) {
                double a = samples[i] - mean;
                double b = samples[i - lag] - mean;
                dot += a * b;
                left += a * a;
                right += b * b;
            }
            if (dot > 0 && dot * dot > 0.30 * left * right) return true;
        }
        return false;
    }

    public Score score(long now) {
        double seconds = Math.max(0.02, (Math.min(end, now) - start) / 1e9);
        int presence = (int) Math.round(100 * Math.min(1, activeSeconds / (seconds * 0.58)));
        double expectedAccents = Math.max(2, seconds * 1e9 / (eighth * 3));
        double timing = accents == 0 ? 0 : precision / accents * Math.min(1, accents / expectedAccents);
        return new Score(presence, (int) Math.round(100 * timing));
    }

    public boolean canTranscribe() { return activeSeconds >= 0.25 && accents >= 2; }

    public RhymeTiming.Marks rhymes(long now) { return rhymeTiming.marks(now); }

    public int offsetMillis(int bar) { return rhymeTiming.offsetMillis(bar); }

    public float[] levels(long now) {
        float[] result = new float[LEVELS];
        long last = Math.floorDiv(Math.min(end, now) - start, FRAME_NS);
        for (int i = 0; i < result.length; i++) {
            long bucket = last - (LEVELS - 1 - i);
            int slot = Math.floorMod(bucket, LEVELS);
            if (bucket >= 0 && levelTimes[slot] == bucket + 1) result[i] = envelope[slot];
        }
        return result;
    }
}

