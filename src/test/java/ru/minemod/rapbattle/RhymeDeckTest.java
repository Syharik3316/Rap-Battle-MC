package ru.minemod.rapbattle;

import java.util.Collections;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

public final class RhymeDeckTest {
    public static void main(String[] args) throws Exception {
        verifyArchive();
        int draws = 0;
        for (String species : List.of("cow", "bee", "skeleton", "creeper", "warden", "ender_dragon", "unknown")) {
            for (int tier = 1; tier <= 3; tier++) {
                var random = new Random(31L * species.hashCode() + tier);
                Set<String> previous = Set.of(), older = Set.of();
                Set<String> openers = new HashSet<>();
                String lastOpener = "";
                List<VerseBook.Bar> signature = VerseBook.signature(species, tier == 1);
                List<VerseBook.Bar> common = VerseBook.signature("unknown", false);
                for (int i = 0; i < 400; i++) {
                    RhymeDeck.Plan plan = VerseBook.draw(species, tier == 1, tier, previous, older, random);
                    Set<String> playerEnds = new HashSet<>();
                    Set<String> mobWords = new HashSet<>();
                    String opener = plan.bars().get(0).word();
                    require(!lastOpener.equals(opener), "rotate original opener on next encounter");
                    lastOpener = opener;
                    openers.add(opener);
                    for (int r = 0; r < tier; r++) {
                        VerseBook.Bar bar = plan.bars().get(r);
                        require((r == 1 ? common : signature).contains(bar), "entire archived quatrain in original slot");
                        List<String> mob = bar.text().lines().map(RhymeDeck::ending).toList();
                        List<String> player = plan.playerRhymes().get(r);
                        require(mob.size() == 4 && player.size() == 4, "four lines per performer");
                        mobWords.add(RhymeDeck.ending(bar.word()));
                        mobWords.addAll(mob);
                        player.forEach(w -> playerEnds.add(RhymeDeck.ending(w)));
                    }
                    require(new HashSet<>(plan.bars()).size() == tier, "no duplicate quatrain in a battle");
                    require(playerEnds.size() == tier * 4, "four distinct player cues per round");
                    require(Collections.disjoint(playerEnds, mobWords), "separate player and mob words");
                    require(Collections.disjoint(playerEnds, previous) && Collections.disjoint(playerEnds, older), "fresh player cues");
                    older = previous;
                    previous = plan.history();
                    draws++;
                }
                require(openers.size() == signature.size(), "rotate through the available original pool");
            }
        }
        List<String> cues = List.of("вокзал", "металл", "порог", "поток");
        require(BattleJudge.cueScore(Set.of("писал", "потерял", "сапог", "цветок"), cues) >= 24,
            "slant rhymes count without repeating prompts");
        require(BattleJudge.cueScore(Set.of("металл"), cues) == 8, "one word cannot score multiple cues");
        System.out.println("Verified " + draws + " reproducible battles and rhyme scoring.");
    }

    private static void verifyArchive() throws Exception {
        var fixture = RhymeDeckTest.class.getResourceAsStream("/rapbattle/verse-pools-1.1.0.tsv");
        if (fixture == null) throw new AssertionError("Missing version 1.1.0 fixture");
        try (var reader = new BufferedReader(new InputStreamReader(fixture, StandardCharsets.UTF_8))) {
            for (String line : reader.lines().filter(l -> !l.startsWith("#")).toList()) {
                String[] columns = line.split("\t");
                for (String species : columns[0].split(",")) {
                    var pool = VerseBook.signature(species, species.equals("unknown_passive"));
                    String text = String.join("\n", pool.stream().map(b -> b.word() + "\n" + b.text()).toList());
                    String actual = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                        .digest(text.getBytes(StandardCharsets.UTF_8)));
                    require(actual.equals(columns[1]), "1.1.0 original lines and order for " + species);
                }
            }
        }
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
