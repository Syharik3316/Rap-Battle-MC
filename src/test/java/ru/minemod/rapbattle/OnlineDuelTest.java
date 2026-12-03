package ru.minemod.rapbattle;

import ru.minemod.rapbattle.audio.VoiceMeter;

import java.io.ByteArrayInputStream;
import java.nio.file.*;
import java.util.*;

import javax.sound.sampled.AudioSystem;

public final class OnlineDuelTest {
    private static void check(boolean value, String test) {
        if (!value) throw new AssertionError(test);
    }

    private static byte[] voice(int bpm) {
        byte[] pcm = new byte[OnlineArchive.turnBytes(bpm)];
        for (int i = 0; i < pcm.length / 2; i++) {
            double t = i / 16000.0, cycle = t % (60.0 / bpm);
            double pulse = cycle < .32 ? Math.min(1, cycle * 80) * Math.exp(-cycle * 5) : 0;
            short s =
                    (short)
                            (6000
                                    * pulse
                                    * (Math.sin(2 * Math.PI * 185 * t)
                                            + .2 * Math.sin(2 * Math.PI * 370 * t)));
            pcm[i * 2] = (byte) s;
            pcm[i * 2 + 1] = (byte) (s >> 8);
        }
        return pcm;
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("rapbattle-online-test");
        var opts = new OnlineNetwork.Options(1, 5, "lyrics", false, true);
        var key = UUID.randomUUID();
        var a = UUID.randomUUID();
        var b = UUID.randomUUID();
        try {
            RapSettings.load(dir);
            check(
                    opts.valid() && opts.speaker(0) == 1 && opts.speaker(9) == 0,
                    "Guest and host alternate for five rounds");
            check(
                    !new OnlineNetwork.Options(3, 6, "runner", true, false).valid()
                            && !new OnlineNetwork.Options(2, 1, "cypher", false, true).valid(),
                    "Reject unsupported rounds and cross-tier tracks");
            var cues = RhymeDeck.onlineCues(10, java.util.Set.of(), new Random(7));
            check(
                    cues.size() == 40 && cues.stream().distinct().count() == 40,
                    "Four individual words per turn");
            var recent = new java.util.HashSet<String>();
            var random = new Random(43);
            for (int i = 0; i < 7; i++) {
                var next = RhymeDeck.onlineCues(10, recent, random);
                check(next.size() == 40 && next.stream().map(RhymeDeck::ending).noneMatch(recent::contains), "No recent cues from either player");
                recent.addAll(next.stream().map(RhymeDeck::ending).toList());
            }
            byte[] pcm = voice(81);
            var loud = VoiceMeter.assess(pcm, 81, "мой панч");
            var quiet = VoiceMeter.assess(new byte[pcm.length], 81, "текст без голоса");
            check(
                    loud.voice() > 70
                            && loud.rhymeHits() >= 3
                            && quiet.voice() == 0
                            && quiet.transcript().isEmpty(),
                    "Use server-side audio to score");
            var access = RapSettings.judgeAccess();
            check(
                    BattleJudge.duel(access, List.of(quiet), List.of(loud)).join().winner() == 1,
                    "B wins");
            check(
                    BattleJudge.duel(access, List.of(loud), List.of(quiet)).join().winner() == 0,
                    "A wins");
            check(
                    BattleJudge.duel(access, List.of(loud), List.of(loud)).join().winner() == -1,
                    "Equal takes draw");
            int len = OnlineArchive.turnBytes(70);
            var tracks = new byte[10][];
            for (int i = 0; i < tracks.length; i++) {
                tracks[i] = new byte[len];
                new Random(i).nextBytes(tracks[i]);
            }
            var e =
                    new OnlineArchive.Entry(
                            key,
                            1978L,
                            a,
                            b,
                            "Anna",
                            "Max",
                            opts,
                            70,
                            1,
                            "Вердикт",
                            cues,
                            Collections.nCopies(10, "Куплет"));
            var data = OnlineArchive.encode(e, tracks);
            check(
                    data.length < OnlineArchive.MAX_FILE,
                    "Worst case five-round recording fits the transfer cap");
            for (String copy : List.of("server", "client-a", "client-b")) {
                var out = dir.resolve(copy);
                OnlineArchive.store(out, key, data);
                var rows = OnlineArchive.list(out);
                check(rows.equals(List.of(e)), "Archive indexes the match");
                var replay = OnlineArchive.open(out, key);
                check(
                        replay.entry().participant(a)
                                && replay.entry().participant(b)
                                && !replay.entry().participant(UUID.randomUUID()),
                        "Only participants own the record");
                for (int i = 0; i < 10; i++)
                    try (var in =
                            AudioSystem.getAudioInputStream(
                                    new ByteArrayInputStream(replay.waves().get(i)))) {
                        check(
                                in.getFormat().getSampleRate() == 16000
                                        && Arrays.equals(in.readAllBytes(), tracks[i]),
                                "Both voices survive every hop");
                    }
            }
        } finally {
            try (var paths = Files.walk(dir)) {
                for (var p : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(p);
            }
        }
        System.out.println(
                "Online duel: both seats, ten microphone clips, fair scoring, draw, and three"
                    + " playable archive copies passed.");
    }
}
