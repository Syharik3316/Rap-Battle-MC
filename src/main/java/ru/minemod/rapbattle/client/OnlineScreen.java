package ru.minemod.rapbattle.client;

import static ru.minemod.rapbattle.OnlineNetwork.*;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import ru.minemod.rapbattle.*;

import java.util.*;

final class OnlineScreen extends TrackMenuScreen {
    private View view;
    private final Screen parent;
    private final OnlineArchive.Replay replay;
    private BattleReplayVoice playback;
    private final DuelSpeaker speaker = new DuelSpeaker();
    private VoiceInput mic;
    private BattleRecord music;
    private long epoch, previewUntil;
    private boolean consent, leaving, playing, replayDone;
    private final VerdictText verdict = new VerdictText();
    private PunchPlayer punch;
    private Button punchButton;
    private String quote = "";
    private int scheduled = -1;
    private final Set<Integer> sent = new HashSet<>();
    private volatile long takeEpoch;
    private volatile int takeTurn = -1;

    OnlineScreen(View v) {
        this(v, null, null);
    }

    private OnlineScreen(View v, OnlineArchive.Replay replay, Screen parent) {
        super(Component.literal("Дуэль у микрофона"));
        view = v;
        this.replay = replay;
        this.parent = parent;
        if (replay != null) playback = new BattleReplayVoice(replay.waves());
    }

    void recordingSaved(java.nio.file.Path dir, UUID id) {
        if (view.phase() != Phase.FINISHED) return;
        java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            try {
                return OnlineArchive.open(dir, id);
            } catch (java.io.IOException error) {
                com.mojang.logging.LogUtils.getLogger().warn("Could not load Rap Battle duel highlight", error);
                return null;
            }
        }).thenAccept(result -> minecraft.execute(() -> {
            if (minecraft.screen == this && !leaving) preparePunch(result);
        }));
    }

    private void preparePunch(OnlineArchive.Replay result) {
        if (punch != null || result == null || result.entry().punchTurn() < 0) return;
        quote = result.entry().quote();
        punch = new PunchPlayer(() -> PunchClip.online(result));
        rebuildWidgets();
    }

    static OnlineScreen replay(OnlineArchive.Replay replay, Screen parent) {
        var e = replay.entry();
        return new OnlineScreen(
                new View(
                        e.id(),
                        Phase.LIVE,
                        e.host(),
                        e.guest(),
                        0,
                        e.options(),
                        0,
                        3,
                        e.bpm(),
                        350,
                        5,
                        e.cues(),
                        e.winner(),
                        e.reason()),
                replay,
                parent);
    }

    boolean matches(UUID id) {
        return replay == null && view.id().equals(id);
    }

    void update(View next) {
        if (leaving) return;
        if (next.phase() == Phase.LIVE && (!consent || view.phase() != Phase.LOBBY)) return;
        if (next.phase() == Phase.LOBBY && next.revision() != view.revision()) consent = false;
        if (browsing()) {
            if (next.phase() != Phase.LOBBY || next.options().tier() != view.options().tier()) dismissCatalogue();
            else updateSelectedTrack(next.options().track());
        }
        if (next.phase() == Phase.LIVE
                || next.phase() == Phase.JUDGING
                || next.phase() == Phase.FINISHED
                || next.phase() == Phase.CLOSED) stopAudio();
        view = next;
        if (view.phase() == Phase.LIVE) arm();
        rebuildWidgets();
    }

    private void arm() {
        epoch = System.nanoTime() + view.delay() * 1_000_000L;
        music = new BattleRecord(view.options().track(), view.bpm());
        if (replay == null) {
            UUID id = view.id();
            mic =
                    new VoiceInput(
                            (start, offset, bytes) -> {
                                if (start == takeEpoch && takeTurn >= 0)
                                    OnlineNetwork.toServer(new Sound(id, takeTurn, offset, bytes));
                            }, false, new ru.minemod.rapbattle.JudgeTrace(id, "микрофон дуэли"));
            mic.prepare();
        }
    }

    private void command(Op op, Options value) {
        OnlineNetwork.toServer(new Action(view.id(), op, view.revision(), value));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    protected void initPanel() {
        int w = Math.min(340, width - 18),
                x = (width - w) / 2,
                half = (w - 6) / 2,
                y = height / 2 - 36;
        if (replay != null && epoch == 0) arm();
        if (view.phase() == Phase.INVITE) {
            if (view.seat() == 1)
                button(x, y + 60, half, "Принять", () -> command(Op.ACCEPT, null));
            button(
                    view.seat() == 1 ? x + half + 6 : x,
                    y + 60,
                    view.seat() == 1 ? half : w,
                    view.seat() == 1 ? "Отказаться" : "Отозвать вызов",
                    this::onClose);
        } else if (view.phase() == Phase.LOBBY) {
            Options o = view.options();
            button(
                    x,
                    y,
                    half,
                    "Темп · " + List.of("Лёгкий", "Средний", "Сложный").get(o.tier() - 1),
                    () ->
                            change(
                                    new Options(
                                            o.tier() % 3 + 1,
                                            o.rounds(),
                                            "",
                                            o.free(),
                                            o.guestFirst())));
            button(
                    x + half + 6,
                    y,
                    half,
                    "Раундов · " + o.rounds(),
                    () ->
                            change(
                                    new Options(
                                            o.tier(),
                                            o.rounds() % view.maxRounds() + 1,
                                            o.track(),
                                            o.free(),
                                            o.guestFirst())));
            button(
                    x,
                    y + 23,
                    w - 56,
                    "Каталог · " + trackLabel(o.track()),
                    () -> {
                        if (music != null) music.stop();
                        music = null;
                        openCatalogue(o.tier(), o.track());
                    });
            button(x + w - 52, y + 23, 52, "Авто", () -> selectTrack(o.tier(), "")).active = !o.track().isEmpty();
            button(
                    x,
                    y + 46,
                    half,
                    o.free() ? "Полный фристайл" : "С рифмами",
                    () ->
                            change(
                                    new Options(
                                            o.tier(),
                                            o.rounds(),
                                            o.track(),
                                            !o.free(),
                                            o.guestFirst())));
            button(
                    x + half + 6,
                    y + 46,
                    half,
                    "Начнёт " + view.name(o.speaker(0)),
                    () ->
                            change(
                                    new Options(
                                            o.tier(),
                                            o.rounds(),
                                            o.track(),
                                            o.free(),
                                            !o.guestFirst())));
            button(
                                    x,
                                    y + 78,
                                    half,
                                    (view.ready() & (1 << view.seat())) != 0
                                            ? "Готов ✓"
                                            : "Готов к записи",
                                    () -> {
                                        consent = true;
                                        command(Op.READY, null);
                                    })
                            .active =
                    (view.ready() & (1 << view.seat())) == 0;
            button(x + half + 6, y + 78, half, "Выйти", this::onClose);
            preview();
        } else if (view.phase() == Phase.CLOSED || view.phase() == Phase.FINISHED || replayDone) {
            punchButton = punch == null ? null : addRenderableWidget(punch.button(Math.min(142, width - 18)));
            button(
                    x,
                    height - 34,
                    w,
                    replay == null ? "Вернуться в мир" : "В архив",
                    this::onClose);
        }
    }

    private Button button(int x, int y, int w, String text, Runnable run) {
        return addRenderableWidget(
                Button.builder(
                                Component.literal(font.plainSubstrByWidth(text, w - 8)),
                                b -> run.run())
                        .bounds(x, y, w, 20)
                        .build());
    }

    private void change(Options o) {
        consent = false;
        command(Op.SETTINGS, o);
    }

    @Override protected void selectTrack(int tier, String id) {
        var o = view.options();
        change(new Options(tier, o.rounds(), id, o.free(), o.guestFirst()));
    }

    private String previewTrack = "";

    private void preview() {
        var o = view.options();
        var beat =
                BattleTimeline.tracks(o.tier()).stream()
                        .filter(t -> t.id().equals(o.track()))
                        .findFirst()
                        .orElse(BattleTimeline.tracks(o.tier()).get(0));
        if (music != null && previewTrack.equals(beat.id()) && System.nanoTime() < previewUntil)
            return;
        if (music != null) music.stop();
        previewTrack = beat.id();
        music = new BattleRecord(beat.id(), beat.bpm());
        music.start();
        previewUntil = System.nanoTime() + Math.round(32 * 60e9 / beat.bpm());
    }

    private double beat(long now) {
        return (now - epoch) * view.bpm() / 60e9;
    }

    private long start(int turn) {
        return epoch + Math.round((4 + turn * 16) * 60e9 / view.bpm());
    }

    @Override
    public void tick() {
        super.tick();
        if (browsing()) return;
        if (view.phase() == Phase.LOBBY) {
            if (System.nanoTime() >= previewUntil) preview();
            return;
        }
        if (view.phase() != Phase.LIVE || replayDone || leaving) return;
        long now = System.nanoTime();
        double beat = beat(now);
        if (beat >= 0 && beat < 4 + 32 * view.options().rounds() && !playing) {
            music.start();
            playing = true;
        }
        int count = view.options().rounds() * 2;
        int turn = (int) Math.floor((beat - 4) / 16);
        if (replay != null) {
            if (turn >= count) {
                replayDone = true;
                stopAudio();
                if (replay.entry().punchTurn() >= 0) preparePunch(replay);
                else rebuildWidgets();
            } else if (turn >= 0) playback.play(turn, (beat - 4 - turn * 16) * 60 / view.bpm());
            return;
        }
        if (turn >= count && playing) {
            music.stop();
            playing = false;
        }
        for (int i = view.seat() == view.options().speaker(0) ? 0 : 1; i < count; i += 2) {
            if (i <= scheduled && !sent.contains(i) && now >= start(i + 1)) {
                var r = mic.result(i + 1).getNow(null);
                if (r != null) {
                    sent.add(i);
                    OnlineNetwork.toServer(new Words(view.id(), i, r.transcript()));
                }
            }
            if (i > scheduled && now >= start(i) - 2_000_000_000L && now < start(i + 1)) {
                takeTurn = i;
                takeEpoch = start(i);
                scheduled = i;
                mic.startTake(i + 1, takeEpoch, start(i + 1), view.bpm());
            }
        }
    }

    void receive(Sound s) {
        if (view.phase() == Phase.LIVE
                && s.turn() >= 0
                && s.turn() < view.options().rounds() * 2
                && view.options().speaker(s.turn()) != view.seat()) speaker.play(s.pcm());
    }

    private void stopAudio() {
        if (music != null) music.stop();
        if (mic != null) {
            mic.close();
            mic = null;
        }
        if (playback != null && replayDone) playback.close();
        if (view.phase() == Phase.LIVE || view.phase() == Phase.JUDGING) speaker.close();
    }

    @Override
    public void onClose() {
        if (backFromCatalogue()) return;
        if (!leaving
                && replay == null
                && view.phase() != Phase.CLOSED
                && view.phase() != Phase.FINISHED) command(Op.LEAVE, null);
        leaving = true;
        minecraft.setScreen(parent);
    }

    @Override
    public void removed() {
        super.removed();
        if (punch != null) punch.close();
        if (!leaving
                && replay == null
                && view.phase() != Phase.CLOSED
                && view.phase() != Phase.FINISHED
                && minecraft.getConnection() != null) command(Op.LEAVE, null);
        leaving = true;
        stopAudio();
        speaker.close();
        if (playback != null) playback.close();
    }

    @Override
    protected void renderPanel(GuiGraphics g, int mx, int my, float delta) {
        int cx = width / 2, y = height / 2;
        g.fillGradient(0, 0, width, height, 0xda131022, 0xd9131e25);
        int color = 0xff70efef;
        g.drawCenteredString(font, view.host() + "   ×   " + view.guest(), cx, 17, 0xffffcbee);
        if (view.phase() == Phase.INVITE) {
            centered(
                    g,
                    view.seat() == 1 ? "Тебя вызывают на баттл" : "Вызов отправлен",
                    y - 41,
                    color);
            centered(g, "Голоса сохранятся у обоих игроков и на сервере.", y - 12, -1);
            centered(g, "Проигравший теряет половину текущего здоровья.", y + 2, 0xffffbb90);
        } else if (view.phase() == Phase.LOBBY) {
            centered(
                    g, "Саундчек · готовы " + Integer.bitCount(view.ready()) + "/2", y - 57, color);
            centered(
                    g,
                    "Бит и условия общие. Изменения сбрасывают готовность.",
                    height - 25,
                    0xffd0c7de);
        } else if (view.phase() == Phase.LIVE && !replayDone) {
            double b = beat(System.nanoTime());
            int count = view.options().rounds() * 2;
            int turn = (int) Math.floor((b - 4) / 16);
            if (turn < 0)
                centered(g, b < 0 ? "Готовимся…" : "Вступление · " + (4 - (int) b), y, color);
            else if (turn >= count) centered(g, "Обрабатываем последние строки…", y, color);
            else {
                int seat = view.options().speaker(turn), line = (int) (b - 4 - turn * 16) / 4;
                int accent = seat == 0 ? 0xffff79cb : color;
                centered(
                        g,
                        "Раунд " + (turn / 2 + 1) + " / " + view.options().rounds(),
                        y - 61,
                        0xffc7bed8);
                centered(
                        g,
                        (replay == null && seat == view.seat() ? "Твой ход · " : "Читает ")
                                + view.name(seat),
                        y - 44,
                        accent);
                int barWidth = Math.min(250, width - 44);
                int x = cx - barWidth / 2;
                for (int i = 0; i < 4; i++) {
                    int py = y - 18 + i * 19;
                    g.fill(x, py, x + barWidth, py + 16, i == line ? 0xee3d344e : 0xb3212030);
                    String cue = view.cues().get(turn * 4 + i);
                    g.drawString(
                            font,
                            cue.isBlank() ? "•    •    •    •" : "•    •    •     " + cue,
                            x + 12,
                            py + 4,
                            i == line ? accent : 0xffb5acc7);
                    if (line == i) {
                        int px = x + (int) ((b - 4) % 4 / 4 * barWidth);
                        g.fill(px, py + 14, Math.min(x + barWidth, px + 5), py + 16, accent);
                    }
                }
                if (mic != null && seat == view.seat())
                    centered(
                            g,
                            mic.status()
                                    + "   "
                                    + BattleTimeline.degrees(mic.cold(turn + 1, System.nanoTime()))
                                    + "°",
                            y + 64,
                            color);
            }
        } else if (view.phase() == Phase.JUDGING)
            centered(g, "Судья выбирает победителя…", y, color);
        else {
            centered(
                    g,
                    view.phase() == Phase.CLOSED
                            ? "Дуэль отменена"
                            : view.winner() < 0 ? "Ничья" : "Победа · " + view.name(view.winner()),
                    y - 39,
                    color);
            int boxWidth = Math.min(360, width - 24);
            int top = y - 16;
            int space = punchButton == null ? 0 : punchButton.getHeight() + 4;
            int buttonY = verdict.draw(g, font, view.message(), quote, "", cx - boxWidth / 2, top, boxWidth, height - 42 - top, space);
            if (punchButton != null) {
                punchButton.setX(cx - punchButton.getWidth() / 2);
                punchButton.setY(buttonY);
            }
        }
    }

    private void centered(GuiGraphics g, String text, int y, int color) {
        g.drawCenteredString(font, text, width / 2, y, color);
    }
}
