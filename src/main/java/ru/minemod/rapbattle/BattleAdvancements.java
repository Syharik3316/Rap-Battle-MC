package ru.minemod.rapbattle;

import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraftforge.registries.ForgeRegistries;

final class BattleAdvancements {
    static void award(ServerPlayer player, String id) {
        var advancement = player.server.getAdvancements().getAdvancement(
            ResourceLocation.fromNamespaceAndPath(RapBattle.ID, id));
        if (advancement != null) player.getAdvancements().award(advancement, "battle");
    }

    static void win(ServerPlayer player, EntityType<?> type, int wins) {
        award(player, "first_win");
        boolean dragon = type == EntityType.ENDER_DRAGON;
        boolean wither = type == EntityType.WITHER;
        if (dragon) award(player, "dragon");
        if (wither) award(player, "wither");
        if (wins >= (dragon || wither ? 1 : BattleMastery.tier(type) + 2)) award(player, "mastery");
    }

    static void restore(ServerPlayer player) {
        var wins = BattleMastery.winsBySpecies(player);
        for (String id : wins.getAllKeys()) {
            var resource = ResourceLocation.tryParse(id);
            if (resource == null || !ForgeRegistries.ENTITY_TYPES.containsKey(resource) || wins.getInt(id) <= 0) continue;
            award(player, "root");
            win(player, ForgeRegistries.ENTITY_TYPES.getValue(resource), wins.getInt(id));
        }
    }

    private BattleAdvancements() {}
}
