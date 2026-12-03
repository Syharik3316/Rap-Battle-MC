package ru.minemod.rapbattle.client;

import ru.minemod.rapbattle.audio.RhymeTiming;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import ru.minemod.rapbattle.BattleNetwork;
import ru.minemod.rapbattle.BattleTimeline;

final class BattleScreen extends Screen {
    private BattleNetwork.State state;
    private final BattleRecord music;
    private final VoiceInput mic;
    private final StageEffects effects = new StageEffects();
    private final LiveStage hud = new LiveStage();
    private final List<MobVerse> verses;
    private final int bpm;
    private final int total;
    private final double nanosPerBeat;
    private long epoch;
    private int scheduled, requestedReply;
    private final boolean comebacks = ru.minemod.rapbattle.RapSettings.battleOptions().comebacks();
    private int announced;
    private int vocalBar = -1;
    private int vocalWord = -1;
    private int checkedBars;
    private int streak;
    private boolean lastRhyme;
    private long rhymeAt;
    private long meterAt;
    private float visibleCold;
    private boolean started;
    private boolean mixed;
    private boolean sent;
    private boolean leaving;
    private boolean dismissed;
    private boolean archived;
    private final BattleReplayVoice playback;
    private final Screen replayParent;
    private final double replayEnd;
    private net.minecraft.server.MinecraftServer reviewServer;
    private boolean replayDone;

    BattleScreen(BattleNetwork.State state) {
        this(state, null, null);
    }

    BattleScreen(BattleNetwork.State state, BattleArchive.Replay replay, Screen parent) {
        super(Component.literal("Моб на бите"));
        this.state = state;
        mic = new VoiceInput(null, false, new ru.minemod.rapbattle.JudgeTrace(state.battleId(), "микрофон"));
        bpm = state.bpm();
        nanosPerBeat = 60_000_000_000.0 / bpm;
        total = BattleTimeline.totalBeats(state.prompts().size());
        music = new BattleRecord(state.track(), bpm);
        verses = new ArrayList<>(state.mobVerses().stream().map(MobVerse::parse).toList());
        playback = replay == null ? null : new BattleReplayVoice(replay.audio());
        replayParent = parent;
        replayEnd = replay == null ? 0 : replay.entry().beats();
    }

    boolean matches(UUID id) { return playback == null && state.battleId().equals(id); }

    private boolean ended() { return playback != null ? replayDone : state.phase().equals("won") || state.phase().equals("lost"); }

    void update(BattleNetwork.State next) {
        if (!state.phase().equals(next.phase())) effects.begin(System.nanoTime());
        state = next;
        if ((ended() || state.phase().equals("closed")) && !archived && mic.recording()) {
            archived = true;
            mic.endTake();
            BattleArchive.save(state, mic.recordings(state.prompts().size()),
                Math.max(.05, Math.min(total, beat(System.nanoTime()))), mic.highlight(state.quote(), state.prompts().size()));
        }
        if (!state.phase().equals("live")) {
            music.stop();
            mic.close();
        }
    }

    void dismiss() {
        dismissed = true;
        minecraft.setScreen(null);
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        if (!started) effects.begin(System.nanoTime());
        if (!started && (state.phase().equals("live") || playback != null)) {
            started = true;
            if (playback == null) {
                mic.prepare();
            } else {
                reviewServer = minecraft.getSingleplayerServer();
                if (reviewServer != null) ru.minemod.rapbattle.BattleManager.review(reviewServer, true);
            }
            music.start();
        }
    }

    private double beat(long now) {
        return epoch == 0 ? 0 : Math.max(0, (now - epoch) / nanosPerBeat);
    }

    private int round(int beat) {
        return Math.min(state.prompts().size(), 1 + Math.max(0, beat - BattleTimeline.COUNT_IN) / BattleTimeline.ROUND_BEATS);
    }

    private int playerStart(int round) {
        return BattleTimeline.COUNT_IN + (round - 1) * BattleTimeline.ROUND_BEATS + BattleTimeline.MOB_BEATS;
    }

    private String stage(int beat) {
        if (ended()) return state.phase().equals("won") ? "WON" : state.phase().equals("closed") ? "STOPPED" : "LOST";
        if (state.phase().equals("llm_wait")) return "LLM";
        if (state.phase().equals("judging") || sent) return "JUDGING";
        if (beat >= total) return "MIX";
        if (beat < BattleTimeline.COUNT_IN) return "INTRO";
        return beat < playerStart(round(beat)) ? "MOB" : "LIVE";
    }

    @Override public void tick() {
        long now = System.nanoTime();
        if (playback != null) {
            tickReplay(now);
            return;
        }
        if (ended()) {
            effects.outcome(minecraft, now, state.phase().equals("won"), state.mobEntityId(), state.cold());
            return;
        }
        if (state.phase().equals("llm_wait") && !leaving) effects.drum(minecraft, now);
        if (!started || leaving || sent || !state.phase().equals("live")) return;
        epoch = music.epoch(now);
        if (epoch == 0) return;
        double position = beat(now);
        int beat = (int) position;
        requestReply(beat);
        updateCombo(now, round(beat));
        if (beat >= total) {
            finishTakes();
            return;
        }
        int round = round(beat);
        int first = playerStart(round);
        bossAccent(beat, round);
        if (scheduled != round) {
            mic.startTake(round, epoch + Math.round(first * nanosPerBeat),
                    epoch + Math.round((first + BattleTimeline.LIVE_BEATS) * nanosPerBeat), bpm);
            scheduled = round;
        }
        if (beat >= first && vocalBar >= 0) {
            music.stopVoice();
            vocalBar = -1;
            vocalWord = -1;
        }
        if (beat >= first - BattleTimeline.MOB_BEATS && beat < first) voice(position, round, first);
    }

    private void requestReply(int beat) {
        if (!comebacks) return;
        int target = Math.min(verses.size() - 1, 1 + Math.floorDiv(beat - playerStart(1) - 5, BattleTimeline.ROUND_BEATS));
        if (target <= requestedReply) return;
        String heard = mic.heardVerse(target);
        int next = playerStart(target) + BattleTimeline.LIVE_BEATS;
        if (beat >= next + 9) { requestedReply = target; return; }
        if (heard.isBlank() && beat < next + 5) return;
        requestedReply = target;
        var marks = mic.rhymes(target, System.nanoTime());
        ru.minemod.rapbattle.OnlineNetwork.toServer(new ru.minemod.rapbattle.Comebacks.Cue(state.battleId(), target, heard, marks.hits()));
    }

    void reply(ru.minemod.rapbattle.Comebacks.Line reply) {
        int i = reply.round();
        if (!comebacks || leaving || sent || i < 1 || i >= verses.size() || i != requestedReply
                || beat(System.nanoTime()) >= playerStart(i + 1) - 4) return;
        String verse = ru.minemod.rapbattle.Comebacks.replaceLast(state.mobVerses().get(i), reply.line());
        verses.set(i, MobVerse.parse(verse));
        ru.minemod.rapbattle.OnlineNetwork.toServer(new ru.minemod.rapbattle.Comebacks.Played(state.battleId(), i));
    }

    private void tickReplay(long now) {
        if (replayDone) return;
        epoch = music.epoch(now);
        if (epoch == 0) return;
        double position = beat(now);
        if (position >= replayEnd) {
            music.stop();
            playback.close();
            replayDone = true;
            effects.begin(now);
            return;
        }
        int round = round((int) position);
        int first = playerStart(round);
        bossAccent((int) position, round);
        if (position >= first) {
            music.stopVoice();
            playback.play(round - 1, (position - first) * 60 / bpm);
        } else if (position >= first - BattleTimeline.MOB_BEATS) {
            voice(position, round, first);
        }
    }

    private void bossAccent(int beat, int round) {
        int turnBeat = beat - playerStart(round);
        music.duck(ru.minemod.rapbattle.BossRhythm.silent(state.boss(), round, turnBeat));
        if (!state.boss().isEmpty() && beat >= BattleTimeline.COUNT_IN && announced != round) {
            announced = round;
            effects.bossRound(minecraft, state.boss(), round);
        }
    }

    private void updateCombo(long now, int currentRound) {
        while (checkedBars < currentRound * RhymeTiming.BARS) {
            int round = checkedBars / RhymeTiming.BARS + 1;
            int bar = checkedBars % RhymeTiming.BARS;
            var marks = mic.rhymes(round, now);
            if (bar >= marks.checked() && round == currentRound) return;
            ++checkedBars;
            lastRhyme = marks.hit(bar);
            streak = lastRhyme ? streak + 1 : 0;
            rhymeAt = now;
        }
    }

    private void voice(double position, int round, int first) {
        double mobBeat = position - (first - BattleTimeline.MOB_BEATS);
        int line = (int) mobBeat / 4;
        int bar = (round - 1) * 4 + line;
        var lyrics = verses.get(round - 1).lines().get(line);
        int word = lyrics.wordAt(mobBeat % 4);
        if (word < 0 || (vocalBar == bar && vocalWord == word)) return;
        vocalBar = bar;
        vocalWord = word;
        if (playback != null) {
            var type = net.minecraft.resources.ResourceLocation.tryParse(state.mobType());
            if (type != null) music.voice(type, line, word, word == lyrics.words().size() - 1);
        } else if (minecraft.level != null) {
            music.voice(minecraft.level.getEntity(state.mobEntityId()), line, word, word == lyrics.words().size() - 1);
        }
    }

    private void finishTakes() {
        if (!mixed) {
            mixed = true;
            music.stop();
            mic.endTake();
        }
        List<BattleNetwork.Take> takes = new ArrayList<>();
        for (int i = 1; i <= state.prompts().size(); i++) {
            var take = mic.result(i).getNow(null);
            if (take == null) return;
            takes.add(new BattleNetwork.Take(take.transcript(), take.voice(), take.rhythm(), take.rhymeHits(), mic.beatMask(i)));
        }
        sent = true;
        mic.close();
        BattleNetwork.submit(state.battleId(), takes);
    }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        if (playback != null) renderBackground(g);
        long now = System.nanoTime();
        double position = Math.min(playback == null ? total : replayEnd, beat(now));
        int beat = (int) position;
        int round = round(beat);
        int start = playerStart(round);
        String stage = stage(beat);
        int remaining = switch (stage) {
            case "INTRO" -> BattleTimeline.COUNT_IN - beat;
            case "MOB" -> start - beat;
            case "LIVE" -> start + BattleTimeline.LIVE_BEATS - beat;
            default -> 0;
        };
        String status = leaving ? "Выход со сцены…" : mic.status();
        if (playback != null) status = "Повтор баттла";
        if (ended() || sent) status = "";
        if (stage.equals("LLM")) status = "Ждём ответ модели · " + (int) effects.seconds(now) + " с";
        else if (stage.equals("MIX")) status = "Распознавание · " + Math.max(0, (int) ((now - epoch - total * nanosPerBeat) / 1e9)) + " с";
        else if (status.equals("Микрофон включён") && !stage.equals("LIVE")) status = "Микрофон ждёт твоего хода";
        boolean live = stage.equals("LIVE");
        int targetCold = mic.cold(live ? round : round - 1, now);
        float ease = meterAt == 0 ? 1f : (float) (1 - Math.exp(-(now - meterAt) / 125_000_000.0));
        visibleCold += (targetCold - visibleCold) * ease;
        meterAt = now;
        float pulse = rhymeAt == 0 ? 0 : Math.max(0, 1 - (now - rhymeAt) / 750_000_000f);
        var combo = live ? new LiveStage.Combo(streak, lastRhyme, pulse) : LiveStage.Combo.NONE;
        hud.render(g, minecraft, width, height, state, stage, position, remaining, bpm,
            Math.round(visibleCold), live ? mic.levels() : null, music.credit(), status, verses,
            effects.seconds(now), effects.drumPulse(now), combo, playback != null);
        if (!state.boss().isEmpty() && (stage.equals("MOB") || live))
            bossCue(g, round, position - start, playback == null ? mic.beatMask(round) : 0);
        super.render(g, mouseX, mouseY, delta);
    }

    private void bossCue(GuiGraphics g, int round, double pos, int mask) {
        boolean dragon = state.boss().equals("dragon");
        int targets = ru.minemod.rapbattle.BossRhythm.targets(state.boss(), round);
        int step = (int)Math.floor(pos);
        String hint = dragon ? "Кристаллы · акцент на сиреневых долях"
            : ru.minemod.rapbattle.BossRhythm.silent("wither", round, step) ? "Тишина · держи темп" : "Иссушитель · поймай возврат бита";
        int x = width / 2 - 48, y = 10;
        g.fill(x - 64, 0, x + 160, 20, 0xdf17101e);
        g.drawCenteredString(font, hint, width / 2, 1, dragon ? 0xffe6bcff : 0xffb6ffda);
        for (int i = 0; i < 16; i++) {
            boolean target = (targets & 1 << i) != 0;
            int color = target ? (mask & 1 << i) != 0 ? 0xff67ffc4 : 0xffc68aff : 0xff59616d;
            g.fill(x + 6*i, y + (target ? 1 : 3), x + 6*i + 4, y + 6, color);
            if (i == step) g.fill(x + 6*i, y + 7, x + 6*i + 4, y + 9, -1);
        }
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (ended() && (key == GLFW.GLFW_KEY_ENTER || key == GLFW.GLFW_KEY_KP_ENTER)) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override public void onClose() {
        if (playback != null) {
            minecraft.setScreen(replayParent);
        } else if (ended()) {
            minecraft.setScreen(null);
        } else if (!leaving) {
            leaving = true;
            mic.close();
            music.stop();
            BattleNetwork.leave(state.battleId());
        }
    }

    @Override public void removed() {
        mic.close();
        music.stop();
        if (playback != null) {
            playback.close();
            if (reviewServer != null) ru.minemod.rapbattle.BattleManager.review(reviewServer, false);
            return;
        }
        if (!dismissed && (!leaving || ended()) && minecraft.getConnection() != null && minecraft.player != null) {
            BattleNetwork.leave(state.battleId());
        }
    }
}
