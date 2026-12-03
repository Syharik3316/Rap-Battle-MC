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
