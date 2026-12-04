package ru.minemod.rapbattle;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.network.protocol.game.ClientboundRotateHeadPacket;
import net.minecraft.network.protocol.game.ClientboundTeleportEntityPacket;
import net.minecraft.network.chat.Component;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.DamageTypeTags;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.common.util.FakePlayer;
import net.minecraftforge.entity.PartEntity;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.EntityJoinLevelEvent;
import net.minecraftforge.event.entity.EntityLeaveLevelEvent;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.living.LivingEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.server.ServerStoppingEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

public final class BattleManager {
    @SubscribeEvent public static void commands(net.minecraftforge.event.RegisterCommandsEvent event) {
        ServerRecordings.commands(event.getDispatcher());
    }
    // Access these maps exclusively on the logical server thread.
    private static final Map<UUID, Duel> PLAYERS = new HashMap<>();
    private static final Map<UUID, Duel> MOBS = new HashMap<>();
    private static final Map<UUID, Grace> GRACE = new HashMap<>();
    private static final Map<ServerLevel, Duel> STAGES = new HashMap<>();
    private static final Map<UUID, BattleNetwork.Preferences> PREFERENCES = new HashMap<>();
    private static volatile MinecraftServer reviewServer;
    private static final String FROZEN = "rapbattle_frozen";
    private static final long SECOND = 1_000_000_000L;

    private record Grace(UUID duelId, int until) {}

    private static final class Duel {
        final UUID id = UUID.randomUUID();
        final ServerPlayer player;
        final Mob mob;
        final ServerLevel level;
        final Vec3 start;
        final List<String> prompts;
        final List<String> verses;
        final boolean comebacks;
        int requestedRound;
        Comebacks.Line offered;
        final List<List<String>> playerRhymes;
        final long songEnds;
        final int tier;
        final int goal;
        final BossBattle boss;
        final BattleTimeline.Beat track;
        final boolean freestyle;
        final String mobType;
        int wins;
        String quote = "";
        String roast = "";
        boolean judging;
        int cold = -1;
        boolean llm;
        BattleJudge.Verdict verdict;
        long revealAt;
        final String mobName;
        long deadline;

        Duel(ServerPlayer player, Mob mob, int tier, int wins) {
            this.player = player;
            this.mob = mob;
            level = player.serverLevel();
            start = player.position();
            this.tier = tier;
            boss = BossBattle.of(mob);
            goal = BattleMastery.goal(mob.getType());
            this.wins = Math.min(goal, wins);
            var options = RapSettings.battleOptions();
            var preference = PREFERENCES.get(player.getUUID());
            comebacks = preference == null ? options.comebacks() : preference.comebacks();
            freestyle = preference == null ? options.freestyle() : preference.freestyle();
            String preferred = preference == null ? options.track(tier) : preference.track(tier);
            track = boss == null ? BattleTimeline.select(id, tier, preferred) : boss.track;
            mobType = BuiltInRegistries.ENTITY_TYPE.getKey(mob.getType()).toString();
            RhymeDeck.Plan plan = boss == null ? VerseBook.draw(player, mob, tier)
                : RhymeDeck.scripted(boss.bars, VerseBook.recentCues(player), new java.util.Random(mob.getRandom().nextLong()));
            List<VerseBook.Bar> bars = plan.bars();
            playerRhymes = freestyle ? bars.stream().map(bar -> List.of("", "", "", "")).toList() : plan.playerRhymes();
            if (!freestyle) VerseBook.remember(player, playerRhymes.stream().flatMap(List::stream).toList());
            prompts = bars.stream().map(VerseBook.Bar::word).toList();
            verses = new java.util.ArrayList<>(bars.stream().map(VerseBook.Bar::text).toList());
            mobName = limit(mob.getName().getString(), 128);
            // Audio runs on a monotonic wall clock even if the server drops below 20 TPS.
            songEnds = System.nanoTime() + Math.round(BattleTimeline.totalBeats(bars.size()) * 60_000_000_000.0 / track.bpm());
            deadline = songEnds + 45 * SECOND;
        }

        void send(String phase, String reason, String judgeName) {
            BattleNetwork.send(player, new BattleNetwork.State(id, phase, mob.getId(), mobName,
                tier, wins, prompts, List.copyOf(verses), playerRhymes, limit(reason, 1024), limit(judgeName, 128), quote, roast,
                phase.equals("won") || phase.equals("lost") ? cold : -1, llm,
                goal, track.id(), track.bpm(), freestyle, boss == null ? "" : boss.id, mobType));
        }
    }

    private static String limit(String text, int maxLength) {
        return text.length() <= maxLength ? text : text.substring(0, maxLength);
    }

    private static Mob asMob(Entity entity) {
        if (entity instanceof PartEntity<?> part) entity = part.getParent();
        return entity instanceof Mob mob ? mob : null;
    }

    private static boolean protectedEntity(Entity entity) {
        if (entity instanceof ServerPlayer player) {
            return PLAYERS.containsKey(player.getUUID());
        }
        Mob mob = asMob(entity);
        return mob != null && MOBS.containsKey(mob.getUUID());
    }

    public static boolean frozen(ServerLevel level) { return reviewing(level.getServer()) || STAGES.containsKey(level); }

    static boolean performing(ServerPlayer player) { return PLAYERS.containsKey(player.getUUID()); }

    static boolean shielded(Entity entity) {
        return entity instanceof ServerPlayer player && RapBattle.online(player.server)
            && (performing(player) || OnlineDuels.onStage(player));
    }

    public static boolean reviewing(MinecraftServer server) {
        return server != null && server == reviewServer;
    }

    public static void review(MinecraftServer server, boolean active) {
        if (active) reviewServer = server;
        else if (reviewServer == server) reviewServer = null;
    }

    static void preferences(ServerPlayer player, BattleNetwork.Preferences options) {
        if (player != null) PREFERENCES.put(player.getUUID(), options);
    }

    static void resetMastery(ServerPlayer player) {
        if (player == null) return;
        if (PLAYERS.containsKey(player.getUUID())) {
            player.displayClientMessage(Component.literal("Сначала закончи текущий баттл."), false);
            return;
        }
        BattleMastery.reset(player);
        player.displayClientMessage(Component.literal("Победы над всеми видами мобов в этом мире сброшены."), false);
    }

    private static boolean encounter(Entity attacker, Entity target) {
        if (!(target.level() instanceof ServerLevel world) || !RapBattle.enabled(world.getServer())) return false;
        if (shielded(target) || shielded(attacker)) return true;
        if (target.level() instanceof ServerLevel level && frozen(level)) return true;
        if (protectedEntity(target) || protectedEntity(attacker)) return true;
        ServerPlayer player;
        Mob mob;
        if (attacker instanceof ServerPlayer source) {
            player = source;
            mob = asMob(target);
        } else if (target instanceof ServerPlayer victim) {
            player = victim;
            mob = asMob(attacker);
        } else {
            return false;
        }
        boolean grace = GRACE.containsKey(player.getUUID())
            || (target instanceof ServerPlayer victim && GRACE.containsKey(victim.getUUID()));
        if (mob == null || !mob.isAlive() || !player.isAlive() || player.isSpectator() || player instanceof FakePlayer
                || !BattleNetwork.present(player.connection.connection)) return grace;
        int tier = BattleMastery.tier(mob);
        int wins = BattleMastery.wins(player, mob);
        if (wins >= BattleMastery.goal(mob.getType())) {
            if (attacker == player) {
                scare(player, mob);
                defeat(player, mob);
                return true;
            }
            return grace;
        }
        if (grace) return true;
        Duel duel = new Duel(player, mob, tier, wins);
        PLAYERS.put(player.getUUID(), duel);
        if (RapBattle.online(player.server)) OnlineDuels.clearTargets(player);
        MOBS.put(mob.getUUID(), duel);
        if (!RapBattle.online(player.server)) STAGES.put(duel.level, duel);
        mob.lookAt(EntityAnchorArgument.Anchor.EYES, player.getEyePosition());
        mob.setYBodyRot(mob.getYRot());
        mob.setYHeadRot(mob.getYRot());
        var tracking = player.serverLevel().getChunkSource().chunkMap;
        tracking.broadcast(mob, new ClientboundTeleportEntityPacket(mob));
        tracking.broadcast(mob, new ClientboundRotateHeadPacket(mob, (byte) (mob.getYHeadRot() * 256 / 360)));
        if (mob.canUpdate()) {
            // Forge saves CanUpdate in entity NBT. The marker lets a reloaded world recover even after a crash.
            mob.getPersistentData().putBoolean(FROZEN, true);
            mob.canUpdate(false);
        }
        mob.getNavigation().stop();
        mob.setDeltaMovement(Vec3.ZERO);
        BattleNetwork.thought(mob, MobThoughts.text(mob, "battle"));
        if (!RapBattle.online(player.server)) BattleNetwork.freeze(duel.level, true);
        duel.send("live", "", "");
        BattleAdvancements.award(player, "root");
        return true;
    }

    @SubscribeEvent
    public static void onMelee(AttackEntityEvent event) {
        if (event.getEntity() instanceof ServerPlayer first && event.getTarget() instanceof ServerPlayer second
                && OnlineDuels.strike(first, second)) { event.setCanceled(true); return; }
        if (encounter(event.getEntity(), event.getTarget())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onDamage(LivingAttackEvent event) {
        if (shielded(event.getEntity())) { event.setCanceled(true); return; }
        if (event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        if (encounter(event.getSource().getEntity(), event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onArrow(ProjectileImpactEvent event) {
        // Start on impact even when an arrow hits a dragon part or an arrow-immune mob.
        // Let the projectile complete its normal hit/return lifecycle (e.g. a Loyalty trident).
        if (event.getRayTraceResult() instanceof EntityHitResult hit
                && (event.getProjectile() instanceof AbstractArrow
                    || event.getProjectile().getOwner() instanceof net.minecraft.world.entity.boss.enderdragon.EnderDragon
                    || event.getProjectile().getOwner() instanceof net.minecraft.world.entity.boss.wither.WitherBoss)) {
            encounter(event.getProjectile().getOwner(), hit.getEntity());
        }
    }

    @SubscribeEvent
    public static void onCreeperFuse(LivingEvent.LivingTickEvent event) {
        // A creeper removes itself when it explodes, before a damage-triggered duel can run.
        if (event.getEntity() instanceof Creeper creeper && creeper.getSwellDir() > 0
                && creeper.getTarget() instanceof ServerPlayer player) {
            encounter(creeper, player);
        }
    }

    static void comeback(ServerPlayer player, Comebacks.Cue cue) {
        if (player == null) return;
        Duel d = PLAYERS.get(player.getUUID());
        int round = cue.round(); // Zero-based index of the mob verse receiving the reply.
        if (d == null || !d.id.equals(cue.id()) || d.judging || !d.comebacks || round <= d.requestedRound
                || round >= d.verses.size() || cue.hits() > 4) return;
        double beat = 60e9 / d.track.bpm();
        long start = d.songEnds - Math.round((d.verses.size() - round) * BattleTimeline.ROUND_BEATS * beat);
        long now = System.nanoTime();
        long deadline = start + Math.round(10 * beat);
        if (now < start - Math.round(14 * beat) || now >= deadline) return;
        d.requestedRound = round;
        d.offered = null;
        String fallback = Comebacks.fallback(cue);
        var access = RapSettings.judgeAccess();
        var job = access.profile().mode() == JudgeProfile.Mode.RULES || cue.heard().isBlank()
            ? java.util.concurrent.CompletableFuture.completedFuture(fallback)
            : BattleJudge.comeback(new JudgeTrace(d.id, "ответка " + round), access, d.mobName, cue.heard(), Math.min(deadline, now + 7 * SECOND))
                .handle((line,error) -> error == null ? Comebacks.clean(line, fallback) : fallback);
        job.thenAccept(line -> player.server.execute(() -> {
            if (PLAYERS.get(player.getUUID()) != d || d.judging || d.requestedRound != round
                    || System.nanoTime() >= start + Math.round(12 * beat)) return;
            if (Comebacks.replaceLast(d.verses.get(round), line).length() > BattleNetwork.MAX_VERSE) return;
            d.offered = new Comebacks.Line(d.id, round, line);
            OnlineNetwork.send(player, d.offered);
        }));
    }

    static void played(ServerPlayer player, Comebacks.Played played) {
        if (player == null) return;
        Duel d = PLAYERS.get(player.getUUID());
        if (d == null || d.judging || d.offered == null || !d.id.equals(played.id()) || d.offered.round() != played.round()) return;
        d.verses.set(played.round(), Comebacks.replaceLast(d.verses.get(played.round()), d.offered.line()));
        d.offered = null;
    }

    static void submit(ServerPlayer sender, UUID id, List<BattleNetwork.Take> takes) {
        if (sender == null) return;
        Duel duel = PLAYERS.get(sender.getUUID());
        if (duel == null || !duel.id.equals(id) || duel.judging || takes.size() != duel.prompts.size()) return;
        long now = System.nanoTime();
        if (now < duel.songEnds - SECOND / 4 || now >= duel.deadline) return;
        for (BattleNetwork.Take take : takes) {
            if (take.voice() < 0 || take.voice() > 100 || take.rhythm() < 0 || take.rhythm() > 100
                    || take.rhymeHits() < 0 || take.rhymeHits() > 4
                    || take.transcript().length() > BattleNetwork.MAX_VERSE) return;
        }
        List<BattleNetwork.Take> cleaned = new java.util.ArrayList<>();
        for (var take : takes) {
            int bonus = duel.boss == null ? 0 : BossRhythm.bonus(duel.boss.id, cleaned.size() + 1, take.accents());
            cleaned.add(take.voice() == 0 ? new BattleNetwork.Take("", 0, 0, 0)
                : new BattleNetwork.Take(take.transcript(), take.voice(), Math.min(100, take.rhythm() + bonus), take.rhymeHits()));
        }
        if (cleaned.stream().anyMatch(take -> take.rhymeHits() == 4)) BattleAdvancements.award(sender, "four_beats");
        MinecraftServer server = sender.server;
        duel.cold = Math.round((float) cleaned.stream()
            .mapToInt(take -> BattleTimeline.delivery(take.voice(), take.rhythm(), take.rhymeHits(), 4))
            .average().orElse(0));
        var access = RapSettings.judgeAccess();
        boolean llmRequested = BattleJudge.usesLlm(access.profile(), cleaned);
        var trace = new JudgeTrace(id, "моб");
        trace.info("Куплеты на сервере через " + Math.max(0, (now - duel.songEnds) / 1_000_000L)
            + " мс после бита; с текстом " + cleaned.stream().filter(t -> !t.transcript().isBlank()).count() + "/" + cleaned.size());
        duel.judging = true;
        duel.deadline = now + (access.profile().verdictTimeout(cleaned.size()) + 20L) * SECOND;
        duel.revealAt = llmRequested ? now + 600_000_000L : now;
        duel.send(llmRequested ? "llm_wait" : "judging", "", "");
        BattleJudge.judge(trace, access, duel.mobName, duel.prompts, duel.verses, duel.playerRhymes, cleaned)
            .whenComplete((verdict, error) -> server.execute(() -> {
                if (PLAYERS.get(sender.getUUID()) != duel) return;
                if (error != null || verdict == null) {
                    cancel(duel, "Судья не вернул результат. Матч окончен вничью.");
                } else {
                    duel.verdict = verdict;
                    if (System.nanoTime() >= duel.revealAt) reveal(duel);
                }
            }));
    }

    private static void reveal(Duel duel) {
        BattleJudge.Verdict verdict = duel.verdict;
        duel.quote = verdict.quote();
        duel.roast = verdict.roast();
        duel.llm = verdict.llm();
        finish(duel, verdict.playerWon(), verdict.reason(), verdict.judgeName());
    }

    static void leave(ServerPlayer player, UUID id) {
        if (player == null) return;
        Duel duel = PLAYERS.get(player.getUUID());
        if (duel != null && duel.id.equals(id)) {
            duel.cold = -1;
            finish(duel, false, "Ты уступил микрофон сопернику.", "Сдача");
        } else {
            Grace grace = GRACE.get(player.getUUID());
            if (grace != null && grace.duelId.equals(id)) {
                // Give the player time to move away after dismissing the verdict.
                GRACE.put(player.getUUID(), new Grace(id, Math.min(grace.until, player.server.getTickCount() + 60)));
            }
        }
    }

    private static void finish(Duel duel, boolean won, String reason, String judge) {
        if (!duel.mob.isAlive() || !duel.player.isAlive() || duel.mob.level() != duel.player.level()) {
            cancel(duel, "Соперник покинул сцену.");
            return;
        }
        release(duel);
        if (duel.verdict != null) MobThoughts.remember(duel.player, duel.mob, won);
        if (won) {
            BattleMastery.recordWin(duel.player, duel.mob, ++duel.wins);
            BattleAdvancements.win(duel.player, duel.mob.getType(), duel.wins);
            if (duel.freestyle) BattleAdvancements.award(duel.player, "freestyle");
            if (BattleTimeline.frostAuraDegrees(won, duel.cold) <= -30) BattleAdvancements.award(duel.player, "deep_freeze");
            defeat(duel.player, duel.mob);
        } else if (!duel.player.isCreative()) {
            float health = duel.player.getHealth();
            if (health > 1) duel.player.setHealth(Math.max(1, health - 4));
        }
        GRACE.put(duel.player.getUUID(), new Grace(duel.id, duel.player.server.getTickCount() + 20 * 30));
        BattleWorldEffects.finish(duel.player, duel.mob, won, duel.cold);
        duel.send(won ? "won" : "lost", reason, judge);
    }

    private static void defeat(ServerPlayer player, Mob mob) {
        mob.setLastHurtByPlayer(player);
        mob.setHealth(0);
        mob.die(player.damageSources().playerAttack(player));
    }

    private static void scare(ServerPlayer player, Mob mob) {
        player.serverLevel().sendParticles(ParticleTypes.CLOUD, mob.getX(), mob.getY(0.65), mob.getZ(),
            12, mob.getBbWidth() / 2, 0.3, mob.getBbWidth() / 2, 0.04);
        BattleNetwork.thought(mob, MobThoughts.text(mob, "mastered"));
    }

    private static void unfreeze(Mob mob) {
        if (!mob.getPersistentData().getBoolean(FROZEN)) return;
        mob.getPersistentData().remove(FROZEN);
        mob.canUpdate(true);
    }

    private static void release(Duel duel) {
        PLAYERS.remove(duel.player.getUUID());
        MOBS.remove(duel.mob.getUUID());
        if (STAGES.remove(duel.level, duel)) BattleNetwork.freeze(duel.level, false);
        unfreeze(duel.mob);
    }

    private static void cancel(Duel duel, String reason) {
        release(duel);
        duel.send("closed", reason, "");
        duel.player.displayClientMessage(Component.literal(reason), false);
    }

    @SubscribeEvent
    public static void onTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END) return;
        int now = event.getServer().getTickCount();
        BattleWorldEffects.tick(now);
        if (RapBattle.enabled(event.getServer())) MobThoughts.tick(event.getServer(), now);
        GRACE.values().removeIf(grace -> grace.until <= now);
        if (PLAYERS.isEmpty()) return;
        for (Duel duel : List.copyOf(PLAYERS.values())) {
            if (duel.player.hasDisconnected()) {
                release(duel);
            } else if (!duel.player.isAlive() || !duel.mob.isAlive() || duel.player.level() != duel.mob.level()
                    || duel.player.position().distanceToSqr(duel.start) > 24 * 24) {
                cancel(duel, "Участник покинул сцену. Баттл окончен.");
            } else if (duel.verdict != null && System.nanoTime() >= duel.revealAt) {
                reveal(duel);
            } else if (System.nanoTime() >= duel.deadline) {
                if (duel.judging) {
                    cancel(duel, "Время судейства истекло. Ничья.");
                } else {
                    finish(duel, false, "Трек закончился. Запись выступления не поступила.", "Время");
                }
            }
        }
    }

    @SubscribeEvent
    public static void onLoad(EntityJoinLevelEvent event) {
        if (!event.getLevel().isClientSide && event.getEntity() instanceof Mob mob
                && !MOBS.containsKey(mob.getUUID())) unfreeze(mob);
    }

    @SubscribeEvent
    public static void onRemove(EntityLeaveLevelEvent event) {
        if (event.getLevel().isClientSide) return;
        UUID id = event.getEntity().getUUID();
        Duel duel = MOBS.get(id);
        if (duel != null) cancel(duel, "Соперник покинул сцену.");
        if (event.getEntity() instanceof ServerPlayer player) {
            duel = PLAYERS.get(id);
            if (duel != null) {
                if (player.hasDisconnected()) release(duel);
                else cancel(duel, "Ты покинул сцену.");
            }
            GRACE.remove(id);
        }
    }

    @SubscribeEvent
    public static void onJoin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && RapBattle.enabled(player.server)
                && BattleNetwork.present(player.connection.connection)) {
            BattleNetwork.freeze(player, frozen(player.serverLevel()));
            BattleAdvancements.restore(player);
        }
    }

    @SubscribeEvent
    public static void onDimension(PlayerEvent.PlayerChangedDimensionEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) BattleNetwork.freeze(player, frozen(player.serverLevel()));
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            PREFERENCES.remove(player.getUUID());
            Duel duel = PLAYERS.get(player.getUUID());
            if (duel != null) release(duel);
            GRACE.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onStop(ServerStoppingEvent event) {
        review(event.getServer(), false);
        List.copyOf(PLAYERS.values()).forEach(BattleManager::release);
        GRACE.clear();
        STAGES.clear();
        PREFERENCES.clear();
        BattleWorldEffects.clear();
    }
}
