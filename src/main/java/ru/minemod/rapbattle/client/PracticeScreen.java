package ru.minemod.rapbattle.client;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.minemod.rapbattle.BattleTimeline;
import ru.minemod.rapbattle.RhymeDeck;
import ru.minemod.rapbattle.audio.RhymeTiming;

final class PracticeScreen extends TrackMenuScreen {
    private enum Phase { SETUP, LIVE, REVIEW }
    private final Screen parent;
    private final String[] tracks;
    private final Random random = new Random();
    private final LiveStage hud = new LiveStage();
    private static final int CREAM = 0xfffff5db, ICE = 0xff8fe8ff, GREEN = 0xffa6ff82, GOLD = 0xffffdd64;
    private Phase phase = Phase.SETUP;
    private int tier = 1, rounds = 2, bpm, scheduled, review;
    private boolean free;
    private BattleRecord music;
    private VoiceInput mic;
    private LiveStage.Practice stage;
    private long epoch;
    private net.minecraft.server.MinecraftServer rehearsalWorld;
    private int checked, streak;
    private long rhymeAt;
    private boolean hit;

    PracticeScreen(Screen parent, String[] choices, boolean free) {
        super(Component.literal("Саундчек · тренировка"));
        this.parent = parent;
        this.free = free;
        tracks = choices.clone();
    }

    private void control(String text, int x, int y, int w, int tint, Runnable action) {
        addRenderableWidget(new StageButton(x, y, w, 19, text, tint, b -> action.run()));
    }

    private int panelWidth() { return Math.min(356, width - 18); }
    private int panelTop() { return Math.max(4, (height - 156) / 2); }

    @Override protected void initPanel() {
        int w = panelWidth() - 20, x = (width - w) / 2, y = panelTop(), half = (w - 4) / 2;
        if (phase == Phase.SETUP) {
            control("Темп · " + TIERS.get(tier - 1), x, y + 48, half, ICE, () -> { tier = tier % 3 + 1; rebuildWidgets(); });
            control("Тактов · " + rounds * 4, x + half + 4, y + 48, half, ICE, () -> { rounds = rounds % 4 + 1; rebuildWidgets(); });
            control("Бит · " + trackLabel(tracks[tier - 1]), x, y + 72, w, ICE, () -> openCatalogue(tier, tracks[tier - 1]));
            control(free ? "Полный фристайл" : "С рифмами", x, y + 96, w, GREEN, () -> { free = !free; rebuildWidgets(); });
            control("▶ К микрофону", x, y + 127, half, GOLD, this::start);
            control("Назад", x + half + 4, y + 127, half, ICE, this::onClose);
        } else if (phase == Phase.REVIEW) {
            if (rounds > 1) {
                control("‹", x, y + 102, 24, ICE, () -> { review = Math.floorMod(review - 1, rounds); rebuildWidgets(); });
                control("›", x + w - 24, y + 102, 24, ICE, () -> { review = (review + 1) % rounds; rebuildWidgets(); });
            }
            control("▶ Ещё раз", x, y + 127, half, GOLD, this::repeat);
            control("Настройки", x + half + 4, y + 127, half, ICE, this::setup);
        }
    }

    private BattleTimeline.Beat beat;
    private void start() {
        var pool = BattleTimeline.tracks(tier);
        beat = pool.stream().filter(t -> t.id().equals(tracks[tier - 1])).findFirst()
            .orElseGet(() -> pool.get(random.nextInt(pool.size())));
        var rhymes = new ArrayList<List<String>>(rounds);
        var cues = free ? java.util.Collections.nCopies(4 * rounds, "") : RhymeDeck.onlineCues(rounds, Set.of(), random);
        for (int i = 0; i < rounds; i++) rhymes.add(List.copyOf(cues.subList(i * 4, i * 4 + 4)));
        stage = new LiveStage.Practice(tier, free, List.copyOf(rhymes));
        repeat();
    }

    private void repeat() {
        var local = minecraft.getSingleplayerServer();
        if (local != null && !local.isPublished()) {
            rehearsalWorld = local;
            ru.minemod.rapbattle.BattleManager.review(local, true);
        }
        bpm = beat.bpm();
        mic = new VoiceInput(null, true);
        mic.prepare();
        music = new BattleRecord(beat.id(), bpm);
        music.start();
        phase = Phase.LIVE;
        epoch = 0;
        scheduled = 0;
        review = 0;
        checked = streak = 0;
        rhymeAt = 0;
        hit = false;
        rebuildWidgets();
    }

    @Override public void tick() {
        super.tick();
        if (phase != Phase.LIVE) return;
        long now = System.nanoTime();
        epoch = music.epoch(now);
        if (epoch == 0) return;
        double step = 60e9 / bpm;
        double position = (now - epoch) / step;
        updateCombo(now);
        int countIn = BattleTimeline.COUNT_IN, turn = BattleTimeline.LIVE_BEATS;
        if (position >= countIn + turn * rounds) {
            mic.endTake();
            mic.close();
            music.stop();
            phase = Phase.REVIEW;
            rebuildWidgets();
            return;
        }
        int round = 1 + Math.max(0, (int)position - countIn) / turn;
        if (round != scheduled) {
            scheduled = round;
            mic.startTake(round, epoch + Math.round((countIn + (round - 1) * turn) * step),
                epoch + Math.round((countIn + round * turn) * step), bpm);
        }
    }

    private void updateCombo(long now) {
        while (checked < rounds * RhymeTiming.BARS) {
            int round = 1 + checked / RhymeTiming.BARS;
            int bar = checked % RhymeTiming.BARS;
            var marks = mic.rhymes(round, now);
            if (bar >= marks.checked()) return;
            checked++;
            hit = marks.hit(bar);
            streak = hit ? streak + 1 : 0;
            rhymeAt = now;
        }
    }

    private String timing(int round, int bar) {
        int ms = mic.offsetMillis(round, bar);
        if (ms == Integer.MAX_VALUE) return "нет акцента рядом с долей";
        if (Math.abs(ms) <= 20) return "точно в долю";
        return "на " + Math.abs(ms) + " мс " + (ms < 0 ? "раньше" : "позже");
    }

    @Override protected void renderPanel(GuiGraphics g, int mx, int my, float delta) {
        if (minecraft.level == null) g.fillGradient(0, 0, width, height, 0xff111722, 0xff242033);
        if (phase == Phase.LIVE) {
            long now = System.nanoTime();
            double position = epoch == 0 ? 0 : Math.max(0, (now - epoch) * bpm / 60e9);
            position = Math.min(position, BattleTimeline.COUNT_IN + BattleTimeline.LIVE_BEATS * rounds - .001);
            int tick = (int) position;
            int round = 1 + Math.max(0, tick - BattleTimeline.COUNT_IN) / BattleTimeline.LIVE_BEATS;
            int remaining = tick < BattleTimeline.COUNT_IN ? BattleTimeline.COUNT_IN - tick
                : BattleTimeline.LIVE_BEATS - (tick - BattleTimeline.COUNT_IN) % BattleTimeline.LIVE_BEATS;
            float pulse = rhymeAt == 0 ? 0 : Math.max(0, 1 - (now - rhymeAt) / 750_000_000f);
            hud.practice(g, minecraft, width, height, stage, position, remaining, bpm, mic.cold(round, now),
                mic.levels(), music.credit(), mic.status(), new LiveStage.Combo(streak, hit, pulse));
            return;
        }
        if (minecraft.level != null) g.fill(0, 0, width, height, 0x7d101520);
        int w = panelWidth(), x = (width - w) / 2, y = panelTop(), cx = width / 2;
        LiveStage.panel(g, x, y, x + w, y + 156, ICE);
        LiveStage.centerTitle(g, font, phase == Phase.SETUP ? "ТРЕНИРОВКА" : "ТВОЯ ПОДАЧА", cx, y + 12, w - 20, 1.65f, GOLD);
        if (phase == Phase.SETUP) {
            g.drawCenteredString(font, "Фристайл под бит", cx, y + 33, CREAM);
        } else {
            var marks = mic.rhymes(review + 1, Long.MAX_VALUE);
            for (int i = 0; i < 4; i++) {
                int bar = review * 4 + i + 1;
                int row = y + 37 + i * 15;
                String rhyme = stage.rhymes().get(review).get(i);
                String label = "Такт " + bar + (rhyme.isEmpty() ? "" : " · " + rhyme);
                boolean onBeat = marks.hit(i);
                g.fill(x + 10, row, x + w - 10, row + 12, 0xbb313443);
                g.fill(x + 10, row, x + 12, row + 12, onBeat ? GREEN : ICE);
                g.drawString(font, font.plainSubstrByWidth(label, w / 2 - 15), x + 16, row + 2, CREAM);
                String feedback = font.plainSubstrByWidth(timing(review + 1, i), w / 2 - 9);
                g.drawString(font, feedback, x + w - 16 - font.width(feedback), row + 2, onBeat ? GREEN : ICE);
            }
            if (rounds > 1) g.drawCenteredString(font, (review + 1) + " / " + rounds, cx, y + 108, CREAM);
        }
    }

    @Override protected void selectTrack(int tier, String id) { tracks[tier - 1] = id; }
    private void setup() {
        stopSession();
        phase = Phase.SETUP;
        rebuildWidgets();
    }
    @Override public void onClose() {
        if (backFromCatalogue()) return;
        if (phase == Phase.SETUP) minecraft.setScreen(parent);
        else setup();
    }
    @Override public void removed() {
        super.removed();
        stopSession();
    }

    private void stopSession() {
        if (rehearsalWorld != null) {
            ru.minemod.rapbattle.BattleManager.review(rehearsalWorld, false);
            rehearsalWorld = null;
        }
        if (music != null) music.stop();
        if (mic != null) mic.close();
    }

    @Override public boolean isPauseScreen() { return false; }
}
