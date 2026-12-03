package ru.minemod.rapbattle;

import static ru.minemod.rapbattle.OnlineNetwork.*;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.*;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.*;
import java.util.concurrent.CompletableFuture;

public final class OnlineDuels {
    private static final long SEC = 1_000_000_000L;
    private static final Map<UUID, Match> players = new HashMap<>();
    private static final Map<UUID, Long> nextInvite = new HashMap<>();

    private static final class Match {
        final UUID id = UUID.randomUUID();
        final ServerPlayer[] p;
        final int max = RapSettings.limit("online.maxRounds", 5, 1, 5);
        Phase phase = Phase.INVITE;
        Options options = new Options(1, Math.min(2, max), "", false, false);
        int revision, ready, bpm;
        long start, deadline, date;
        byte[][] audio;
        int[] written;
        String[] words;
        String quote = "";
        List<String> cues = List.of();

        Match(ServerPlayer a, ServerPlayer b) {
            p = new ServerPlayer[] {a, b};
            deadline =
                    System.nanoTime() + SEC * RapSettings.limit("online.inviteSeconds", 30, 5, 120);
        }

        long turnStart(int turn) {
            return start + Math.round((4 + turn * 16) * 60e9 / bpm);
        }

        int seat(ServerPlayer player) {
            return p[0] == player ? 0 : 1;
        }

        void show(int winner, String message) {
            for (int i = 0; i < 2; i++) {
                int delay =
                        phase == Phase.LIVE
                                ? (int)
                                        Math.max(
                                                0,
                                                (start - System.nanoTime()) / 1_000_000L
                                                        - Math.min(500, p[i].latency / 2))
                                : 0;
                send(
                        p[i],
                        new View(
                                id,
                                phase,
                                p[0].getGameProfile().getName(),
                                p[1].getGameProfile().getName(),
                                i,
                                options,
                                revision,
                                ready,
                                bpm,
                                delay,
                                max,
                                cues,
                                winner,
                                message));
            }
        }

        void begin() {
            phase = Phase.LIVE;
            var beat = BattleTimeline.select(id, options.tier(), options.track());
            options =
                    new Options(
                            options.tier(),
                            options.rounds(),
                            beat.id(),
                            options.free(),
                            options.guestFirst());
            bpm = beat.bpm();
            int turns = options.rounds() * 2;
            if (options.free()) {
                cues = Collections.nCopies(turns * 4, "");
            } else {
                var recent = VerseBook.recentCues(p[0]);
                recent.addAll(VerseBook.recentCues(p[1]));
                cues = RhymeDeck.onlineCues(turns, recent, new Random(id.getLeastSignificantBits()));
                for (var player : p) VerseBook.remember(player, cues);
            }
            written = new int[turns];
            audio = new byte[turns][];
            words = new String[turns];
            start = System.nanoTime() + 2 * SEC;
            date = System.currentTimeMillis();
            for (var player : p) BattleAdvancements.award(player, "root");
            deadline = turnStart(turns) + 36 * SEC;
            show(-1, "");
        }
    }

    static boolean onStage(ServerPlayer p) {
        Match m = players.get(p.getUUID());
        return m != null && m.phase != Phase.INVITE;
    }

    static boolean strike(ServerPlayer a, ServerPlayer b) {
        if (!RapBattle.online(a.server)
                || a == b
                || a instanceof FakePlayer
                || b instanceof FakePlayer
                || !BattleNetwork.present(a.connection.connection)
                || !BattleNetwork.present(b.connection.connection)) return false;
        if (a.isSpectator() || b.isSpectator() || !b.isAlive() || !a.isAlive()) return false;
        if (players.containsKey(a.getUUID())
                || players.containsKey(b.getUUID())
                || BattleManager.performing(a)
                || BattleManager.performing(b)
                || nextInvite.getOrDefault(a.getUUID(), 0L) > System.nanoTime()) return true;
        Match m = new Match(a, b);
        for (var p : m.p) players.put(p.getUUID(), m);
        nextInvite.put(a.getUUID(), System.nanoTime() + 10 * SEC);
        m.show(-1, "");
        return true;
    }

    static void action(ServerPlayer player, Action msg) {
        var m = players.get(player.getUUID());
        if (m == null || !m.id.equals(msg.id())) return;
        int seat = m.seat(player);
        if (msg.op() == Op.LEAVE) {
            leave(m, seat);
            return;
        }
        if (m.phase == Phase.INVITE && msg.op() == Op.ACCEPT && seat == 1) {
            if (BattleManager.performing(player) || BattleManager.performing(m.p[0]) || !near(m)) {
                close(m, "Участники больше не рядом или уже на сцене.");
                return;
            }
            m.phase = Phase.LOBBY;
            m.deadline =
                    System.nanoTime()
                            + SEC * RapSettings.limit("online.lobbySeconds", 120, 20, 600);
            for (var p : m.p) clearTargets(p);
            m.show(-1, "");
        } else if (m.phase == Phase.LOBBY && msg.revision() == m.revision) {
            if (msg.op() == Op.SETTINGS
                    && msg.options() != null
                    && msg.options().valid()
                    && msg.options().rounds() <= m.max) {
                m.options = msg.options();
                m.revision++;
                m.ready = 0;
                m.show(-1, "");
            } else if (msg.op() == Op.READY) {
                m.ready |= 1 << seat;
                if (m.ready == 3) m.begin();
                else m.show(-1, "");
            }
        }
    }

    private static boolean near(Match m) {
        return m.p[0].level() == m.p[1].level() && m.p[0].distanceToSqr(m.p[1]) < 32 * 32;
    }

    static void clearTargets(ServerPlayer p) {
        for (var mob :
                p.serverLevel()
                        .getEntitiesOfClass(
                                Mob.class, p.getBoundingBox().inflate(64), e -> e.getTarget() == p))
            mob.setTarget(null);
    }

    static void audio(ServerPlayer player, Sound s) {
        var m = players.get(player.getUUID());
        if (m == null
                || !m.id.equals(s.id())
                || m.phase != Phase.LIVE
                || s.turn() < 0
                || s.turn() >= m.audio.length
                || m.options.speaker(s.turn()) != m.seat(player)) return;
        int limit = OnlineArchive.turnBytes(m.bpm);
        int offset = s.offset(), length = s.pcm().length;
        if (offset < 0
                || (offset & 1) != 0
                || length < 2
                || length > 640
                || (length & 1) != 0
                || offset >= limit) return;
        long now = System.nanoTime(), expected = m.turnStart(s.turn()) + offset * SEC / 32000;
        if (now < expected - 350_000_000L || now > expected + 2 * SEC) return;
        // A little overlap is normal with hardware timestamps. Never store or relay the same
        // samples twice.
        int until = Math.min(limit, offset + length), from = Math.max(offset, m.written[s.turn()]);
        if (until <= from) return;
        if (m.audio[s.turn()] == null) m.audio[s.turn()] = new byte[limit];
        System.arraycopy(s.pcm(), from - offset, m.audio[s.turn()], from, until - from);
        m.written[s.turn()] = until;
        var clean =
                from == offset && until == offset + length
                        ? s
                        : new Sound(
                                s.id(),
                                s.turn(),
                                from,
                                Arrays.copyOfRange(s.pcm(), from - offset, until - offset));
        relay(m.p[1 - m.seat(player)], clean);
    }

    static void words(ServerPlayer player, Words w) {
        var m = players.get(player.getUUID());
        if (m == null
                || !m.id.equals(w.id())
                || m.phase != Phase.LIVE
                || w.turn() < 0
                || w.turn() >= m.words.length
                || m.options.speaker(w.turn()) != m.seat(player)
                || m.words[w.turn()] != null
                || System.nanoTime() < m.turnStart(w.turn() + 1) - 350_000_000L) return;
        m.words[w.turn()] = w.text().strip();
    }

    private static void judge(Match m) {
        m.phase = Phase.JUDGING;
        m.show(-1, "Судья слушает последние такты…");
        byte[][] audio = m.audio;
        var one = new ArrayList<BattleNetwork.Take>();
        var two = new ArrayList<BattleNetwork.Take>();
        var access = RapSettings.judgeAccess();
        var trace = new JudgeTrace(m.id, "дуэль");
        trace.info("После последнего такта прошло " + (System.nanoTime() - m.turnStart(m.words.length)) / 1_000_000L
                + " мс; ответов распознавателя " + Arrays.stream(m.words).filter(Objects::nonNull).count() + "/" + m.words.length);
        CompletableFuture.supplyAsync(
                        () -> {
                            for (int i = 0; i < audio.length; i++) {
                                var t =
                                        audio[i] == null
                                                ? new BattleNetwork.Take("", 0, 0, 0)
                                                : ru.minemod.rapbattle.audio.VoiceMeter.assess(
                                                        audio[i],
                                                        m.bpm,
                                                        Objects.toString(m.words[i], ""));
                                (m.options.speaker(i) == 0 ? one : two).add(t);
                            }
                            return true;
                        })
                .thenCompose(done -> {
                    trace.info("Анализ звука обоих игроков завершён");
                    return BattleJudge.duel(trace, access, one, two);
                })
                .whenComplete(
                        (result, error) ->
                                m.p[0].server.execute(
                                        () -> {
                                            if (players.get(m.p[0].getUUID()) != m
                                                    || m.phase != Phase.JUDGING) return;
                                            if (result != null) m.quote = result.quote();
                                            finish(
                                                    m,
                                                    error == null ? result.winner() : -1,
                                                    error == null
                                                            ? result.reason()
                                                            : "Судья недоступен. Ничья.",
                                                    true);
                                        }));
    }

    private static void detach(Match m) {
        for (var p : m.p) players.remove(p.getUUID(), m);
    }

    private static void close(Match m, String message) {
        detach(m);
        m.phase = Phase.CLOSED;
        m.show(-1, message);
    }

    private static void leave(Match m, int seat) {
        if (m.phase == Phase.LIVE || m.phase == Phase.JUDGING)
            finish(m, 1 - seat, "Соперник покинул сцену.", false);
        else close(m, "Приглашение или настройка дуэли отменены.");
    }

    private static void finish(Match m, int winner, String reason, boolean completed) {
        detach(m);
        m.phase = Phase.FINISHED;
        if (winner >= 0) {
            var loser = m.p[1 - winner];
            if (loser.isAlive()) loser.setHealth(Math.max(.01f, loser.getHealth() * .5f));
        }
        if (completed) {
            for (var p : m.p) BattleAdvancements.award(p, "online_stage");
            if (winner >= 0) {
                BattleAdvancements.award(m.p[winner], "online_win");
                if (m.options.rounds() == 5)
                    BattleAdvancements.award(m.p[winner], "online_marathon");
            }
        }
        m.show(winner, reason);
        var transcript = Arrays.stream(m.words).map(w -> Objects.toString(w, "")).toList();
        var e =
                new OnlineArchive.Entry(
                        m.id,
                        m.date,
                        m.p[0].getUUID(),
                        m.p[1].getUUID(),
                        m.p[0].getGameProfile().getName(),
                        m.p[1].getGameProfile().getName(),
                        m.options,
                        m.bpm,
                        winner,
                        reason,
                        m.cues,
                        transcript, m.quote);
        ServerRecordings.save(m.p[0].server, e, m.audio);
    }

    @SubscribeEvent
    public static void tick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !RapBattle.online(event.getServer())) return;
        long now = System.nanoTime();
        nextInvite.values().removeIf(t -> t <= now);
        for (var m : new HashSet<>(players.values())) {
            if (m.phase == Phase.INVITE || m.phase == Phase.LOBBY) {
                if (now >= m.deadline || !near(m)) close(m, "Время вышло или участники разошлись.");
            } else if (m.phase == Phase.LIVE
                    && now >= m.turnStart(m.words.length) + 400_000_000L
                    && (now >= m.deadline || Arrays.stream(m.words).allMatch(Objects::nonNull)))
                judge(m);
        }
        ServerRecordings.tick(event.getServer());
    }

    @SubscribeEvent
    public static void target(LivingChangeTargetEvent e) {
        if (BattleManager.shielded(e.getNewTarget())) e.setNewTarget(null);
    }

    @SubscribeEvent
    public static void visibility(LivingEvent.LivingVisibilityEvent e) {
        if (BattleManager.shielded(e.getEntity()) && e.getLookingEntity() instanceof Mob)
            e.modifyVisibility(0);
    }

    @SubscribeEvent
    public static void death(LivingDeathEvent e) {
        if (BattleManager.shielded(e.getEntity())) {
            e.setCanceled(true);
            e.getEntity().setHealth(1);
        }
    }

    @SubscribeEvent
    public static void exit(PlayerEvent.PlayerLoggedOutEvent e) {
        depart(e);
    }

    @SubscribeEvent
    public static void dimension(PlayerEvent.PlayerChangedDimensionEvent e) {
        depart(e);
    }

    private static void depart(PlayerEvent e) {
        var m = players.get(e.getEntity().getUUID());
        if (m != null && e.getEntity() instanceof ServerPlayer p) leave(m, m.seat(p));
    }

    @SubscribeEvent
    public static void stop(ServerStoppingEvent e) {
        for (var m : new HashSet<>(players.values())) {
            if (m.audio != null) finish(m, -1, "Сервер остановлен. Ничья.", false);
            else close(m, "Сервер остановлен.");
        }
        nextInvite.clear();
        ServerRecordings.stop();
    }

    static void adminEdit(ServerPlayer p, AdminEdit edit) {
        if (!p.hasPermissions(4)) return;
        try {
            var profile = edit.profile();
            if (profile == null
                    || profile.mode() == null
                    || profile.connection() == null
                    || profile.criticism() == null
                    || profile.endpoint() == null
                    || profile.model() == null
                    || profile.keyEnv() == null) return;
            String key =
                    edit.key().isEmpty() ? RapSettings.savedJudgeKey(profile) : edit.key().strip();
            if (edit.test())
                BattleJudge.testConnection(profile, key)
                        .thenAccept(reply -> p.server.execute(() -> send(p, new Notice(reply))));
            else {
                RapSettings.saveJudge(profile, key);
                send(p, new Notice("Настройки серверного судьи сохранены."));
            }
        } catch (Exception error) {
            send(p, new Notice("Проверь URL, имя модели и настройки ключа."));
        }
    }

    private OnlineDuels() {}
}
