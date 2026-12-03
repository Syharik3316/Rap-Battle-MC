package ru.minemod.rapbattle;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.registries.ForgeRegistries;

final class BattleMastery {
    private static final String MASTERY = "rapbattle_mastery";

    static int tier(Mob mob) {
        return tier(mob.getType());
    }

    static int goal(EntityType<?> type) {
        if (type == EntityType.ENDER_DRAGON || type == EntityType.WITHER) return 1;
        int tier = tier(type);
        return RapSettings.limit("mastery.tier" + tier, tier + 2, 1, 100);
    }

    static int tier(EntityType<?> type) {
        if (type == EntityType.ENDER_DRAGON || type == EntityType.WITHER || type == EntityType.WARDEN
                || type == EntityType.ELDER_GUARDIAN || type == EntityType.RAVAGER
                || type == EntityType.EVOKER || type == EntityType.PIGLIN_BRUTE) return 3;
        if (type.getCategory() == MobCategory.MONSTER || type == EntityType.IRON_GOLEM
                || type == EntityType.POLAR_BEAR) return 2;
        return 1;
    }

    static int wins(ServerPlayer player, Mob mob) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(MASTERY)
            .getInt(ForgeRegistries.ENTITY_TYPES.getKey(mob.getType()).toString());
    }

    static CompoundTag winsBySpecies(ServerPlayer player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(MASTERY);
    }

    static void reset(ServerPlayer player) {
        player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).remove(MASTERY);
    }

    static void recordWin(ServerPlayer player, Mob mob, int wins) {
        CompoundTag persisted = child(player.getPersistentData(), Player.PERSISTED_NBT_TAG);
        child(persisted, MASTERY).putInt(ForgeRegistries.ENTITY_TYPES.getKey(mob.getType()).toString(), wins);
    }

    // Forge copies PlayerPersisted to the replacement entity on death and dimension travel.
    static CompoundTag child(CompoundTag parent, String key) {
        if (!parent.contains(key, Tag.TAG_COMPOUND)) parent.put(key, new CompoundTag());
        return parent.getCompound(key);
    }
}
