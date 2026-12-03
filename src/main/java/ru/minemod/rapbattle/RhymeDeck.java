package ru.minemod.rapbattle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

public final class RhymeDeck {
    private static final Pattern END = Pattern.compile("([\\p{L}]+)[^\\p{L}]*$");
    private static final List<String> FAMILIES;
    static {
        try (var reader = new java.io.BufferedReader(new java.io.InputStreamReader(java.util.Objects.requireNonNull(
                RhymeDeck.class.getResourceAsStream("/rapbattle/rhymes.txt")), java.nio.charset.StandardCharsets.UTF_8))) {
            FAMILIES = reader.lines().filter(line -> !line.isBlank()).toList();
        } catch (java.io.IOException error) {
            throw new ExceptionInInitializerError(error);
        }
    }

    record Plan(List<VerseBook.Bar> bars, List<List<String>> playerRhymes, Set<String> history) {}

    static String ending(String line) {
        var m = END.matcher(line);
        return m.find() ? m.group(1).toLowerCase(Locale.ROOT).replace('ё', 'е') : "";
    }

    static Plan draw(List<VerseBook.Bar> species, List<VerseBook.Bar> common, int rounds,
                     Set<String> previous, Set<String> older, Random random) {
        Set<String> history = new HashSet<>();
        Set<String> unavailable = new HashSet<>();
        List<VerseBook.Bar> bars = new ArrayList<>();
        for (int i = 0; i < rounds; i++) {
            // Version 1.1 uses species / cypher / species in this order, shortened by difficulty.
            List<VerseBook.Bar> candidates = new ArrayList<>(i == 1 ? common : species);
            candidates.removeAll(bars);
            Collections.shuffle(candidates, random);
            int slot = i;
            VerseBook.Bar bar = candidates.stream().min(java.util.Comparator.comparingInt(b ->
                repeatPenalty(previous, slot, b.word()) * 4 + repeatPenalty(older, slot, b.word()))).orElseThrow();
            bars.add(bar);
            history.add("@" + bar.word());
            history.add("@" + slot + "/" + bar.word());
            bar.text().lines().map(RhymeDeck::ending).forEach(unavailable::add);
            unavailable.add(ending(bar.word()));
        }
        return cuesFor(bars, previous, older, random, history, unavailable);
    }

    static Plan scripted(List<VerseBook.Bar> bars, Set<String> recent, Random random) {
        Set<String> unavailable = new HashSet<>();
        for (var bar : bars) {
            bar.text().lines().map(RhymeDeck::ending).forEach(unavailable::add);
        }
        return cuesFor(bars, recent, Set.of(), random, new HashSet<>(), unavailable);
    }

    public static List<String> onlineCues(int turns, Set<String> recent, Random random) {
        return drawCues(turns, random, new HashSet<>(recent)).stream().flatMap(List::stream).toList();
    }

    private static Plan cuesFor(List<VerseBook.Bar> bars, Set<String> previous, Set<String> older, Random random,
                                Set<String> history, Set<String> unavailable) {
        unavailable.addAll(previous);
        unavailable.addAll(older);
        var cues = drawCues(bars.size(), random, unavailable);
        cues.forEach(row -> row.forEach(word -> history.add(ending(word))));
        return new Plan(List.copyOf(bars), cues, Set.copyOf(history));
    }

    private static List<List<String>> drawCues(int turns, Random random, Set<String> unavailable) {
        List<String> families = new ArrayList<>(FAMILIES);
        Collections.shuffle(families, random);
        List<List<String>> cues = new ArrayList<>();
        var family = families.iterator();
        for (int i = 0; i < turns; i++) {
            List<String> words = new ArrayList<>(4);
            while (words.size() < 4 && family.hasNext()) {
                List<String> candidates = new ArrayList<>(List.of(family.next().split(" ")));
                candidates.removeIf(w -> unavailable.contains(ending(w)));
                if (candidates.size() < 2) continue;
                Collections.shuffle(candidates, random);
                for (String cue : candidates.subList(0, 2)) {
                    unavailable.add(ending(cue));
                    words.add(cue);
                }
            }
            if (words.size() != 4) throw new IllegalStateException("Rhyme deck exhausted");
            if (random.nextBoolean()) Collections.swap(words, 1, 2);
            cues.add(List.copyOf(words));
        }
        return List.copyOf(cues);
    }

    private static int repeatPenalty(Set<String> history, int slot, String theme) {
        if (history.contains("@" + slot + "/" + theme)) return 2;
        return history.contains("@" + theme) ? 1 : 0;
    }
}
