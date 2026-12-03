package ru.minemod.rapbattle.client;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

record MobVerse(List<Line> lines) {
    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+(?:[-‑’'][\\p{L}\\p{N}]+)*");

    record Word(int start, int end, double beat) {}

    record Line(String text, List<String> cells, List<Word> words) {
        int wordAt(double beat) {
            int i = words.size() - 1;
            while (i >= 0 && words.get(i).beat() > beat) i--;
            return i;
        }
    }

    static MobVerse parse(String text) {
        return new MobVerse(text.lines().filter(line -> !line.isBlank()).map(MobVerse::parseLine).toList());
    }

    private static Line parseLine(String text) {
        var matched = WORD.matcher(text).results().toList();
        int prefix = matched.size() - 1;
        var cells = new ArrayList<String>(4);
        var words = new ArrayList<Word>(matched.size());
        for (int cell = 0; cell < 3; cell++) {
            int start = cell * prefix / 3;
            int end = (cell + 1) * prefix / 3;
            cells.add(start == end ? "" : text.substring(matched.get(start).start(), matched.get(end - 1).end()));
            for (int i = start; i < end; i++) {
                var match = matched.get(i);
                words.add(new Word(match.start(), match.end(), cell + (double) (i - start) / (end - start)));
            }
        }
        var rhyme = matched.get(prefix);
        cells.add(rhyme.group());
        words.add(new Word(rhyme.start(), rhyme.end(), 3));
        return new Line(text, List.copyOf(cells), List.copyOf(words));
    }
}
