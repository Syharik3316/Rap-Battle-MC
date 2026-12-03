package ru.minemod.rapbattle;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;
import java.util.regex.Pattern;

final class RhymeDeck {
    private static final Pattern END = Pattern.compile("([\\p{L}]+)[^\\p{L}]*$");
    private static final List<String> FAMILIES = List.of(
        "вокзал металл финал пропал квартал пьедестал", "порог пирог сапог восток поток рывок",
        "мост хвост рост пост помост нарост", "портрет ответ билет рассвет дуэт сюжет",
        "огонь ладонь гармонь тронь бронь конь", "пилот полёт разворот самолёт водомёт поворот",
        "пружина долина картина лавина малина витрина", "карман туман диван капкан экран фонтан",
        "колесо лицо крыльцо кольцо яйцо словцо", "багаж вираж гараж этаж пейзаж мираж",
        "балкон дракон закон жетон вагон лимон", "магнит гранит зенит летит кипит гремит",
        "бумага отвага бродяга шпага влага фляга", "платок каток молоток моток цветок свисток",
        "парад наряд отряд обряд заряд водопад", "весна волна сосна луна струна стена",
        "звезда борозда поезда слюда узда слобода", "луч ключ колюч могуч летуч жгуч",
        "гаражи миражи чертежи этажи рубежи ножи", "сапфир эфир кумир пунктир буксир мундир",
        "река строка рука щека мука доска", "песок висок носок колосок брусок поясок",
        "берлога дорога тревога подмога немного строго", "игра жара нора пора мошкара мишура",
        "причал кричал звучал молчал встречал качал", "орбита защита сюита свита ракита элита"
    );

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

    static Plan scripted(List<VerseBook.Bar> bars, Random random) {
        Set<String> unavailable = new HashSet<>();
        for (var bar : bars) {
            bar.text().lines().map(RhymeDeck::ending).forEach(unavailable::add);
        }
        return cuesFor(bars, Set.of(), Set.of(), random, new HashSet<>(), unavailable);
    }

    static List<String> onlineCues(int turns, Random random) {
        List<String> families = new ArrayList<>(FAMILIES);
        Collections.shuffle(families, random);
        var result = new ArrayList<String>(turns * 4);
        for (int i = 0; i < turns * 2; i++) {
            var words = new ArrayList<>(List.of(families.get(i).split(" ")));
            Collections.shuffle(words, random);
            result.addAll(words.subList(0, 2));
        }
        return List.copyOf(result);
    }

    private static Plan cuesFor(List<VerseBook.Bar> bars, Set<String> previous, Set<String> older, Random random,
                                Set<String> history, Set<String> unavailable) {
        unavailable.addAll(previous);
        unavailable.addAll(older);
        List<String> families = new ArrayList<>(FAMILIES);
        Collections.shuffle(families, random);
        List<List<String>> cues = new ArrayList<>();
        var family = families.iterator();
        for (int i = 0; i < bars.size(); i++) {
            List<String> words = new ArrayList<>(4);
            while (words.size() < 4 && family.hasNext()) {
                List<String> candidates = new ArrayList<>(List.of(family.next().split(" ")));
                candidates.removeIf(w -> unavailable.contains(ending(w)));
                if (candidates.size() < 2) continue;
                Collections.shuffle(candidates, random);
                for (String cue : candidates.subList(0, 2)) {
                    history.add(ending(cue));
                    unavailable.add(ending(cue));
                    words.add(cue);
                }
            }
            if (words.size() != 4) throw new IllegalStateException("Rhyme deck exhausted");
            if (random.nextBoolean()) Collections.swap(words, 1, 2);
            cues.add(List.copyOf(words));
        }
        return new Plan(List.copyOf(bars), List.copyOf(cues), Set.copyOf(history));
    }

    private static int repeatPenalty(Set<String> history, int slot, String theme) {
        if (history.contains("@" + slot + "/" + theme)) return 2;
        return history.contains("@" + theme) ? 1 : 0;
    }
}
