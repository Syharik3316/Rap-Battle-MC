package ru.minemod.rapbattle.client;

import java.util.List;
import java.util.UUID;
import ru.minemod.rapbattle.BattleTimeline;

public final class MobVerseTest {
    public static void main(String[] args) {
        String text = "Эй, MC! Я из снега сделал ледяной микрофон.";
        var line = MobVerse.parse(text).lines().get(0);
        require(line.text().equals(text), "The displayed text preserves punctuation.");
        require(line.cells().get(3).equals("микрофон"), "The last cell holds the rhyme.");
        List<String> expected = List.of("Эй", "MC", "Я", "из", "снега", "сделал", "ледяной", "микрофон");
        require(line.words().stream().map(word -> text.substring(word.start(), word.end())).toList().equals(expected),
            "All words are scheduled in the original order.");
        int index = 0;
        double previous = -1;
        double fastestTick = .05 * 210 / 60;
        for (var word : line.words()) {
            double beat = word.beat();
            require(beat - previous > fastestTick, "Each word has room for a client tick at the fastest BPM.");
            require(line.wordAt(beat) == index && line.wordAt(beat - .001) == index - 1, "Word start is exact.");
            previous = beat;
            index++;
        }
        require(previous == 3 && line.wordAt(3.99) == expected.size() - 1, "The rhyme lands on beat four.");
        require(MobVerse.parse("Голос!").lines().get(0).wordAt(3) == 0, "A one-word line keeps its rhyme.");

        for (int tier = 1; tier <= 3; tier++) {
            var tracks = new java.util.HashSet<String>();
            for (int seed = 0; seed < BattleTimeline.tracks(tier).size(); seed++) tracks.add(BattleTimeline.trackId(new UUID(0, seed), tier));
            require(tracks.size() == BattleTimeline.tracks(tier).size() && tracks.size() >= 9, "Each tier has its own rotation.");
            var catalog = TrackMenuScreen.searchTracks(tier, " ");
            require(catalog.size() == tracks.size() && catalog.stream().allMatch(t -> tracks.contains(t.id())),
                "The browser lists every selectable track in this tier.");
        }
        var matches = TrackMenuScreen.searchTracks(1, "92  mARCell");
        require(matches.stream().anyMatch(t -> t.id().equals("clash"))
            && matches.stream().allMatch(t -> t.artist().equalsIgnoreCase("Marcell") && t.bpm() == 92),
            "Search artist and BPM in any order.");
        require(TrackMenuScreen.searchTracks(2, "BLACK OPS").stream().anyMatch(t -> t.id().equals("black-ops-128"))
            && TrackMenuScreen.searchTracks(2, "no-such-song-314159").isEmpty(), "Search titles and handle empty results.");
        require(BattleTimeline.degrees(0) == 30 && BattleTimeline.degrees(50) == -15
            && BattleTimeline.degrees(100) == -60, "Hot, frost threshold, and cold match the thermometer scale.");
        require(BattleTimeline.frostAuraDegrees(false, 84) == 0 && BattleTimeline.frostAuraDegrees(false, 100) == 0
            && BattleTimeline.frostAuraDegrees(true, 49) == 0 && BattleTimeline.frostAuraDegrees(true, 50) == -15
            && BattleTimeline.frostAuraDegrees(true, 84) == -46, "Only winners at the frost threshold earn their aura.");
        System.out.println("Word timing, tier track rotation, and frost threshold passed.");
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
