package ru.minemod.rapbattle;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.item.enchantment.FrostWalkerEnchantment;

final class BattleWorldEffects {
    private record Frost(ServerPlayer player, ServerLevel level, int strength, int until) {}

    private static final Map<UUID, Frost> FROST = new HashMap<>();

    private BattleWorldEffects() {}

    static void finish(ServerPlayer player, Mob mob, boolean won, int cold) {
        ServerLevel level = player.serverLevel();
        if (won) {
            double y = Math.min(mob.getY(0.65), player.getY() + 3);
            level.sendParticles(ParticleTypes.FIREWORK, mob.getX(), y, mob.getZ(), 28, .5, .45, .5, .22);
            level.sendParticles(ParticleTypes.END_ROD, mob.getX(), y, mob.getZ(), 14, .8, .45, .8, .14);
        } else {
            FROST.remove(player.getUUID());
            level.sendParticles(ParticleTypes.LARGE_SMOKE, player.getX(), player.getY(.55), player.getZ(),
                16, .6, .35, .6, .04);
            level.sendParticles(ParticleTypes.ASH, player.getX(), player.getY(.9), player.getZ(),
                18, .8, .5, .8, .06);
        }
        int degrees = BattleTimeline.frostAuraDegrees(won, cold);
        if (degrees == 0) return;
        int strength = 1 + (-degrees - 15) / 15;
        // Vanilla's temporary ice obeys Forge's block-placement event and normal melting.
        FrostWalkerEnchantment.onEntityMoved(player, level, player.blockPosition(), strength - 1);
        var frost = new Frost(player, level, strength, player.server.getTickCount() + 36 + 12 * strength);
        FROST.put(player.getUUID(), frost);
        snow(frost, strength * 9);
    }

    private static void snow(Frost frost, int count) {
        ServerPlayer player = frost.player();
        double spread = .45 + frost.strength() * .28;
        frost.level().sendParticles(ParticleTypes.SNOWFLAKE, player.getX(), player.getY(.55), player.getZ(),
            count, spread, .33 + .09 * frost.strength(), spread, .04 + .025 * frost.strength());
    }

    static void tick(int now) {
        var iterator = FROST.values().iterator();
        while (iterator.hasNext()) {
            Frost frost = iterator.next();
            if (now >= frost.until() || !frost.player().isAlive() || frost.player().hasDisconnected()
                    || frost.player().level() != frost.level()) {
                iterator.remove();
            } else if (now % 5 == 0) {
                snow(frost, 2 + frost.strength() * 3);
            }
        }
    }

    static void clear() {
        FROST.clear();
    }
}
