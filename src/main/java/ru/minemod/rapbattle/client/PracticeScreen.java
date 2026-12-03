package ru.minemod.rapbattle.client;

import java.util.List;
import java.util.Random;
import java.util.Set;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.minemod.rapbattle.BattleTimeline;
import ru.minemod.rapbattle.RhymeDeck;

final class PracticeScreen extends TrackMenuScreen {
    private enum Phase { SETUP, LIVE, REVIEW }
    private final Screen parent;
    private final String[] tracks;
    private final Random random = new Random();
    private Phase phase = Phase.SETUP;
    private int tier = 1, rounds = 2, bpm, scheduled, review;
    private boolean free;
    private BattleRecord music;
    private VoiceInput mic;
    private List<String> cues;
    private long epoch;
    private net.minecraft.server.MinecraftServer rehearsalWorld;
    private double position;

    PracticeScreen(Screen parent, String[] choices, boolean free) {
        super(Component.literal("Саундчек · тренировка"));
        this.parent = parent;
        this.free = free;
        tracks = choices.clone();
    }

    private void control(String text, int x, int y, int w, Runnable action) {
        addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(text, w - 8)), b -> action.run())
                .bounds(x, y, w, 20).build());
    }

    @Override protected void initPanel() {
        int w = Math.min(330, width - 18), x = (width - w) / 2, y = height / 2 - 48, half = (w - 4) / 2;
        if (phase == Phase.SETUP) {
            control("Темп · " + TIERS.get(tier - 1), x, y, half, () -> { tier = tier % 3 + 1; rebuildWidgets(); });
            control("Тактов · " + rounds * 4, x + half + 4, y, half, () -> { rounds = rounds % 4 + 1; rebuildWidgets(); });
            control("Каталог · " + trackLabel(tracks[tier - 1]), x, y + 24, w, () -> openCatalogue(tier, tracks[tier - 1]));
            control(free ? "Полный фристайл" : "С рифмами", x, y + 48, w, () -> { free = !free; rebuildWidgets(); });
            control("К микрофону", x, y + 78, half, this::start);
            control("Назад", x + half + 4, y + 78, half, this::onClose);
        } else if (phase == Phase.REVIEW) {
            control("Выход " + (review + 1) + "/" + rounds + " ›", x, height - 51, w, () -> { review = (review + 1) % rounds; rebuildWidgets(); });
            control("Ещё раз", x, height - 26, half, this::repeat);
            control("Настройки", x + half + 4, height - 26, half, this::setup);
        }
    }

    private BattleTimeline.Beat beat;
    private void start() {
        var pool = BattleTimeline.tracks(tier);
        beat = pool.stream().filter(t -> t.id().equals(tracks[tier - 1])).findFirst()
            .orElseGet(() -> pool.get(random.nextInt(pool.size())));
        cues = free ? List.of() : RhymeDeck.onlineCues(rounds, Set.of(), random);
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
        position = 0;
        rebuildWidgets();
    }

    @Override public void tick() {
        super.tick();
        if (phase != Phase.LIVE) return;
        long now = System.nanoTime();
        epoch = music.epoch(now);
        if (epoch == 0) return;
        double step = 60e9 / bpm;
        position = (now - epoch) / step;
        if (position >= 4 + 16 * rounds) {
            mic.endTake();
            mic.close();
            music.stop();
            phase = Phase.REVIEW;
            rebuildWidgets();
            return;
        }
        int round = 1 + Math.max(0, (int)position - 4) / 16;
        if (round != scheduled) {
            scheduled = round;
            mic.startTake(round, epoch + Math.round((4 + (round - 1) * 16) * step),
                epoch + Math.round((4 + round * 16) * step), bpm);
        }
    }

    private String timing(int round, int bar) {
        int ms = mic.offsetMillis(round, bar);
        if (ms == Integer.MAX_VALUE) return "нет акцента рядом с долей";
        if (Math.abs(ms) <= 20) return "точно в долю";
        return "на " + Math.abs(ms) + " мс " + (ms < 0 ? "раньше" : "позже");
    }

    @Override protected void renderPanel(GuiGraphics g, int mx, int my, float delta) {
        renderBackground(g);
        int cx = width / 2, cy = height / 2;
        g.drawCenteredString(font, title, cx, 13, 0xff80ebeb);
        if (phase == Phase.SETUP) return;
        if (phase == Phase.REVIEW) {
            for (int i = 0; i < 4; i++) {
                String feedback = timing(review + 1, i);
                g.drawCenteredString(font, "Такт " + (review * 4 + i + 1) + " · " + feedback, cx, cy - 48 + i * 18, 0xffcee9f2);
            }
            return;
        }
        int bar = Math.max(0, (int)(position - 4) / 4);
        int step = Math.floorMod((int)position, 4);
        String line = position < 4 ? "Вступай через " + (4 - (int)position)
            : free ? "Такт " + (bar + 1) + "/" + (4 * rounds) : cues.get(bar);
        g.pose().pushPose();
        g.pose().translate(cx, cy - 22, 0);
        g.pose().scale(1.7f, 1.7f, 1);
        g.drawCenteredString(font, line, 0, 0, 0xffffdf93);
        g.pose().popPose();
        for (int i = 0; i < 4; i++) {
            int x = cx - 39 + i * 20;
            int lift = step == i ? (int)(5 * Math.sin(Math.PI * (position % 1))) : 0;
            g.fill(x, cy + 10 - lift, x + 17, cy + 15 - lift, step == i ? 0xff76eff5 : 0xff5d616e);
        }
        if (bar > 0) g.drawCenteredString(font, "Прошлая концовка · " + timing(1 + (bar - 1) / 4, (bar - 1) % 4), cx, cy + 33, 0xffd0d5dd);
        g.drawCenteredString(font, font.plainSubstrByWidth(music.credit(), width - 16), cx, height - 26, 0xffb0baca);
        g.drawCenteredString(font, mic.status(), cx, height - 14, 0xffa4d5cc);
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
