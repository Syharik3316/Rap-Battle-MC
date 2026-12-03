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
    // Access these maps exclusively on the logical server thread.
    private static final Map<UUID, Duel> PLAYERS = new HashMap<>();
    private static final Map<UUID, Duel> MOBS = new HashMap<>();
    private static final Map<UUID, Grace> GRACE = new HashMap<>();
    private static final Map<UUID, Fright> FRIGHTENED = new HashMap<>();
    private static final String FROZEN = "rapbattle_frozen";
    private static final long SECOND = 1_000_000_000L;

    private record Grace(UUID duelId, int until) {}
    private record Fright(ServerPlayer player, Mob mob, int until) {}

    private static final class Duel {
        final UUID id = UUID.randomUUID();
        final ServerPlayer player;
        final Mob mob;
        final Vec3 start;
        final List<String> prompts;
        final List<String> verses;
        final List<List<String>> playerRhymes;
        final long songEnds;
        final int tier;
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
            start = player.position();
            this.tier = tier;
            this.wins = wins;
            RhymeDeck.Plan plan = VerseBook.draw(player, mob, tier);
            List<VerseBook.Bar> bars = plan.bars();
            playerRhymes = plan.playerRhymes();
            prompts = bars.stream().map(VerseBook.Bar::word).toList();
            verses = bars.stream().map(VerseBook.Bar::text).toList();
            mobName = limit(mob.getName().getString(), 128);
            // Audio runs on a monotonic wall clock even if the server drops below 20 TPS.
            songEnds = System.nanoTime() + Math.round(BattleTimeline.totalBeats(tier) * BattleTimeline.beatMillis(id, tier) * 1_000_000);
            deadline = songEnds + 30 * SECOND;
        }

        void send(String phase, String reason, String judgeName) {
            BattleNetwork.send(player, new BattleNetwork.State(id, phase, mob.getId(), mobName,
                tier, wins, prompts, verses, playerRhymes, limit(reason, 1024), limit(judgeName, 128), quote, roast,
                phase.equals("won") || phase.equals("lost") ? cold : -1, llm));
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
        return mob != null && (MOBS.containsKey(mob.getUUID()) || FRIGHTENED.containsKey(mob.getUUID()));
    }

    private static boolean encounter(Entity attacker, Entity target) {
        if (target.level().isClientSide) return false;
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
        if (mob == null || !mob.isAlive() || !player.isAlive() || player.isSpectator() || player instanceof FakePlayer) return grace;
        int tier = BattleMastery.tier(mob);
        int wins = BattleMastery.wins(player, mob);
        if (wins >= tier + 2) {
            scare(player, mob);
            defeat(player, mob);
            return true;
        }
        if (grace) return true;
        Duel duel = new Duel(player, mob, tier, wins);
        PLAYERS.put(player.getUUID(), duel);
        MOBS.put(mob.getUUID(), duel);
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
        duel.send("live", "", "");
        return true;
    }

    @SubscribeEvent
    public static void onMelee(AttackEntityEvent event) {
        if (encounter(event.getEntity(), event.getTarget())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onDamage(LivingAttackEvent event) {
        if (event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) return;
        if (encounter(event.getSource().getEntity(), event.getEntity())) event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onArrow(ProjectileImpactEvent event) {
        // Start on impact even when an arrow hits a dragon part or an arrow-immune mob.
        // Let the projectile complete its normal hit/return lifecycle (e.g. a Loyalty trident).
        if (event.getProjectile() instanceof AbstractArrow && event.getRayTraceResult() instanceof EntityHitResult hit) {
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

    static void submit(ServerPlayer sender, UUID id, List<BattleNetwork.Take> takes) {
        if (sender == null) return;
        Duel duel = PLAYERS.get(sender.getUUID());
        if (duel == null || !duel.id.equals(id) || duel.judging || takes.size() != duel.tier) return;
        long now = System.nanoTime();
        if (now < duel.songEnds - SECOND / 4 || now >= duel.deadline) return;
        for (BattleNetwork.Take take : takes) {
            if (take.voice() < 0 || take.voice() > 100 || take.rhythm() < 0 || take.rhythm() > 100
                    || take.rhymeHits() < 0 || take.rhymeHits() > 4
                    || take.transcript().length() > BattleNetwork.MAX_VERSE) return;
        }
        List<BattleNetwork.Take> cleaned = takes.stream().map(take -> take.voice() == 0
                ? new BattleNetwork.Take("", 0, 0, 0)
                : take).toList();
        MinecraftServer server = sender.server;
        duel.cold = Math.round((float) cleaned.stream()
            .mapToInt(take -> BattleTimeline.delivery(take.voice(), take.rhythm(), take.rhymeHits(), 4))
            .average().orElse(0));
        var access = RapSettings.judgeAccess();
        boolean llmRequested = BattleJudge.usesLlm(access.profile(), cleaned);
        duel.judging = true;
        duel.deadline = now + 75 * SECOND;
        duel.revealAt = llmRequested ? now + 2_400_000_000L : now;
        duel.send(llmRequested ? "llm_wait" : "judging", "", "");
        BattleJudge.judge(access, duel.mobName, duel.prompts, duel.verses, duel.playerRhymes, cleaned)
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
        if (won) {
            BattleMastery.recordWin(duel.player, duel.mob, ++duel.wins);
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
        player.displayClientMessage(Component.literal(mob.getName().getString() + " узнаёт тебя и дрожит от страха!"), true);
    }

    private static void tickFear(MinecraftServer server, int now) {
        if (now % 10 == 0) {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                if (!player.isAlive() || player.isSpectator() || player.hasDisconnected()
                        || PLAYERS.containsKey(player.getUUID()) || !BattleMastery.hasWins(player)) continue;
                for (Mob mob : player.serverLevel().getEntitiesOfClass(Mob.class, player.getBoundingBox().inflate(5))) {
                    if (!mob.isAlive() || mob.distanceToSqr(player) > 25 || protectedEntity(mob)
                            || BattleMastery.wins(player, mob) < BattleMastery.tier(mob) + 2
                            || !mob.hasLineOfSight(player)) continue;
                    FRIGHTENED.put(mob.getUUID(), new Fright(player, mob, now + 16));
                    mob.getNavigation().stop();
                    mob.setTarget(null);
                    scare(player, mob);
                }
            }
        }
        var iterator = FRIGHTENED.values().iterator();
        while (iterator.hasNext()) {
            Fright fright = iterator.next();
            Mob mob = fright.mob;
            ServerPlayer player = fright.player;
            if (!mob.isAlive() || !player.isAlive() || player.isSpectator() || player.hasDisconnected()
                    || player.level() != mob.level() || mob.distanceToSqr(player) > 100 || PLAYERS.containsKey(player.getUUID())) {
                iterator.remove();
            } else if (now >= fright.until) {
                iterator.remove();
                defeat(player, mob);
            } else if ((fright.until - now) % 4 == 0) {
                // Short backward steps, including on mobs whose normal AI would turn to attack.
                double dx = mob.getX() - player.getX(), dz = mob.getZ() - player.getZ();
                double length = Math.max(0.01, Math.hypot(dx, dz));
                mob.setDeltaMovement(dx / length * 0.16, 0.08, dz / length * 0.16);
                mob.hasImpulse = true;
            }
        }
    }

    private static void unfreeze(Mob mob) {
        if (!mob.getPersistentData().getBoolean(FROZEN)) return;
        mob.getPersistentData().remove(FROZEN);
        mob.canUpdate(true);
    }

    private static void release(Duel duel) {
        PLAYERS.remove(duel.player.getUUID());
        MOBS.remove(duel.mob.getUUID());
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
        tickFear(event.getServer(), now);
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
        FRIGHTENED.remove(id);
        Duel duel = MOBS.get(id);
        if (duel != null) cancel(duel, "Соперник покинул сцену.");
        if (event.getEntity() instanceof ServerPlayer player) {
            FRIGHTENED.values().removeIf(f -> f.player == player);
            duel = PLAYERS.get(id);
            if (duel != null) {
                if (player.hasDisconnected()) release(duel);
                else cancel(duel, "Ты покинул сцену.");
            }
            GRACE.remove(id);
        }
    }

    @SubscribeEvent
    public static void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            FRIGHTENED.values().removeIf(f -> f.player == player);
            Duel duel = PLAYERS.get(player.getUUID());
            if (duel != null) release(duel);
            GRACE.remove(player.getUUID());
        }
    }

    @SubscribeEvent
    public static void onStop(ServerStoppingEvent event) {
        List.copyOf(PLAYERS.values()).forEach(BattleManager::release);
        GRACE.clear();
        FRIGHTENED.clear();
        BattleWorldEffects.clear();
    }
}
