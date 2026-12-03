package ru.minemod.rapbattle;

import java.nio.file.Files;
import java.util.List;

public final class JudgeTest {
    public static void main(String[] args) throws Exception {
        var temp = Files.createTempDirectory("rapbattle-judge-test-");
        var path = temp.resolve("rapbattle.properties");
        try {
            Files.writeString(path, "judge.provider=openai\njudge.endpoint=http://127.0.0.1:11434/v1/chat/completions\n"
                + "judge.model=fixture-model\nvoice.device=Test mic\n");
            RapSettings.load(temp);
            var old = RapSettings.judgeProfile();
            require(old.mode() == JudgeProfile.Mode.BALANCED && old.connection() == JudgeProfile.Connection.LOCAL,
                "Existing Ollama config should migrate to Balanced.");
            var base = new JudgeProfile(JudgeProfile.Mode.BALANCED, JudgeProfile.Connection.OPENAI,
                "https://example.test/v1/", "fixture", "TEST_JUDGE_KEY");
            require(base.address().getPath().equals("/v1/chat/completions"), "Complete a common OpenAI base URL.");
            var custom = new JudgeProfile(JudgeProfile.Mode.ACCURATE, JudgeProfile.Connection.ANTHROPIC,
                "https://example.test/judge", "fixture", "TEST_JUDGE_KEY");
            RapSettings.saveJudge(custom, "session-fixture");
            require(RapSettings.judgeAccess().key().equals("session-fixture")
                && !Files.readString(path).contains("session-fixture"), "Entered keys are session-only.");
            RapSettings.load(temp);
            require(RapSettings.judgeProfile().equals(custom) && RapSettings.get("voice.device", "").equals("Test mic"),
                "Settings must round trip without dropping the microphone configuration.");
            RapSettings.saveJudge(new JudgeProfile(JudgeProfile.Mode.RULES, custom.connection(),
                custom.endpoint(), custom.model(), custom.keyEnv()), "");

            for (String line : List.of("е е коса коса", "коса скала зола гитара коса скала зола гитара коса скала зола гитара",
                    "снежок порог вокзал металл")) {
                var verdict = evaluate(line, 100, 100, 4);
                require(!verdict.playerWon() && verdict.reason().contains("снизили оценку"), verdict.reason());
            }
            require(evaluate("Снежок навалился на старый порог. Я вышел на сцену и сразу замолк. "
                    + "Ты искал мой голос, пока я взорвал вокзал. А бас высекает искры, будто расплавленный металл.",
                    85, 82, 3).playerWon(), "Varied lyrics and timing should still be able to win.");
            var soundOnly = evaluate("", 100, 100, 4);
            require(soundOnly.reason().startsWith("У тебя 44,") && !soundOnly.llm(), "Limit scores without a transcript.");
            for (var boss : BossBattle.values()) {
                var plan = RhymeDeck.scripted(boss.bars, new java.util.Random(19));
                require(plan.bars().size() == (boss == BossBattle.DRAGON ? 5 : 4)
                    && plan.playerRhymes().stream().allMatch(row -> row.size() == 4), "Boss scripts fit the battle packet.");
                require(BattleTimeline.tracks(3).contains(boss.track), "Boss uses an installed beat.");
                require(plan.bars().stream().allMatch(bar -> bar.text().lines().count() == 4), "Playable boss verses.");
            }
        } finally {
            Files.deleteIfExists(path);
            Files.deleteIfExists(temp);
        }
        System.out.println("Judge settings migration and fallback repetition, cue-only, and no-transcript cases passed.");
    }

    private static BattleJudge.Verdict evaluate(String text, int voice, int rhythm, int hits) {
        return BattleJudge.judge("Овца", List.of("снег"), List.of(
            "Белым снегом лежало руно\nТы из шерсти построил кино\nНа экране один только я\nДаже титры — фамилия «Бя»"),
            List.of(List.of("снежок", "порог", "вокзал", "металл")),
            List.of(new BattleNetwork.Take(text, voice, rhythm, hits))).join();
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
