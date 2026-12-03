package ru.minemod.rapbattle.client;

import ru.minemod.rapbattle.audio.VoiceMeter;
import ru.minemod.rapbattle.audio.RhymeTiming;

import java.util.Random;

/** Run with java ru.minemod.rapbattle.audio.VoiceMeterTest. Uses generated PCM only. */
public final class VoiceMeterTest {
    private static final long START = 2_000_000_000L;
    private static final int FRAMES = 400;
    private static final long END = START + FRAMES * VoiceMeter.FRAME_NS;
    private enum Input { SILENCE, TONE, NOISE, ON_BEAT, LATE }

    private static VoiceMeter fixture(Input input) {
        VoiceMeter meter = new VoiceMeter(START, END, 120);
        short[] frame = new short[VoiceMeter.FRAME];
        Random noise = new Random(722);
        for (int f = 0; f < FRAMES; f++) {
            for (int i = 0; i < frame.length; i++) {
                double t = (f * frame.length + i) / (double) VoiceMeter.RATE;
                double cycle = (t + (input == Input.LATE ? 0.39 : 0)) % 0.5;
                double pulse = cycle < 0.32 ? Math.min(1, cycle * 80) * Math.exp(-cycle * 5) : 0;
                double carrier = Math.sin(2 * Math.PI * 185 * t) + 0.2 * Math.sin(2 * Math.PI * 370 * t);
                frame[i] = (short) switch (input) {
                    case SILENCE -> 0;
                    case TONE -> 5000 * carrier;
                    case NOISE -> 5000 * (noise.nextDouble() - 0.5);
                    case ON_BEAT, LATE -> 6000 * pulse * carrier;
                };
            }
            meter.frame(frame, 0, frame.length, START + f * VoiceMeter.FRAME_NS);
        }
        return meter;
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }

    public static void main(String[] args) {
        VoiceMeter silence = fixture(Input.SILENCE);
        VoiceMeter voice = fixture(Input.ON_BEAT);
        VoiceMeter.Score onBeat = voice.score(END);
        VoiceMeter.Score late = fixture(Input.LATE).score(END);
        require(silence.score(END).cold() == 0 && !silence.canTranscribe(), "Silence earned a score");
        require(!fixture(Input.TONE).canTranscribe() && fixture(Input.TONE).score(END).voice() < 15, "Steady tone scored as speech");
        require(!fixture(Input.NOISE).canTranscribe(), "Broadband noise opened transcription");
        require(voice.canTranscribe() && onBeat.voice() > 65, "Voiced syllables went undetected: " + onBeat);
        require(onBeat.rhythm() > late.rhythm() + 40, "Beat alignment did not affect rhythm: " + onBeat + " " + late);
        require(voice.rhymes(END).checked() == 4 && voice.rhymes(END).hits() == 4,
            "Detected audio accents should hit the fourth beat of each bar: " + voice.rhymes(END));
        require(silence.rhymes(END).hits() == 0, "Silence must not award a rhyme hit.");
        for (int bpm : new int[] {81, 120, 180}) verifyRhymeWindow(bpm);
        float[] levels = voice.levels(END);
        boolean peak = false;
        for (float v : levels) peak |= v > 0.2f;
        require(levels.length == 48 && peak && levels[levels.length - 1] == 0, "Invalid rolling waveform");
        var spans = java.util.List.of(new PunchClip.Span("Барабан молчит.",0,2100),
            new PunchClip.Span("Фитиль ушёл в отпуск!",3000,4900), new PunchClip.Span("Дай огня.",5100,6700));
        String words = "Барабан молчит. Фитиль ушёл в отпуск! Дай огня.";
        var cut = PunchClip.locate(2,"ушёл в отпуск",words,120000,spans).orElseThrow();
        require(cut.round() == 2 && cut.from() == 41600 && cut.to() == 85600, "Use speech timestamps and leave room around the quote");
        require(PunchClip.locate(2,"выдумка",words,120000,spans).isEmpty(), "Never export an invented quote");
        require(PunchClip.locate(2,"Дай огня",words,120000,java.util.List.of()).orElseThrow().to() == 120000, "Keep the whole take without timestamps");
        System.out.println("Synthetic PCM passed: on beat " + onBeat + ", late " + late);
    }

    private static void verifyRhymeWindow(int bpm) {
        var timing = new RhymeTiming(START, bpm);
        double beat = 60_000_000_000.0 / bpm;
        timing.accent(START + Math.round(3.12 * beat));
        timing.accent(START + Math.round(7.32 * beat));
        timing.accent(START + Math.round(10.90 * beat));
        timing.accent(START + Math.round(11.02 * beat));
        timing.accent(START + Math.round(14 * beat));
        require(timing.marks(START + Math.round(3.16 * beat)).checked() == 0, "The timing window must settle first.");
        require(timing.offsetMillis(1) > 0 && timing.offsetMillis(2) >= 0 && timing.offsetMillis(3) == Integer.MAX_VALUE,
            "Practice keeps the closest signed offset and distinguishes a missing accent.");
        var complete = timing.marks(START + Math.round(16 * beat));
        require(complete.checked() == 4 && complete.mask() == 0b0101, "Late or repeated onset miscount at " + bpm);
        require(ru.minemod.rapbattle.BattleTimeline.delivery(70, 65, 2, 2)
            > ru.minemod.rapbattle.BattleTimeline.delivery(70, 65, 0, 2), "Rhyme hits must improve cold.");
    }
}
