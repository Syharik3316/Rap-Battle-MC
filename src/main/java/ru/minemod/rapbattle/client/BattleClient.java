package ru.minemod.rapbattle.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.commands.arguments.EntityAnchorArgument;
import net.minecraft.world.entity.LivingEntity;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import ru.minemod.rapbattle.BattleNetwork;
import ru.minemod.rapbattle.RapSettings;

@Mod.EventBusSubscriber(modid = "rapbattle", value = Dist.CLIENT)
public final class BattleClient {
    private static ResourceLocation frozenDimension;

    private BattleClient() {}

    public static void show(BattleNetwork.State state) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return;
        if (client.screen instanceof BattleScreen screen && screen.matches(state.battleId())) {
            if (state.phase().equals("closed")) {
                screen.update(state);
                screen.dismiss();
            } else {
                screen.update(state);
            }
        } else if (!state.phase().equals("closed") && client.player.isAlive()) {
            if (client.level.getEntity(state.mobEntityId()) instanceof LivingEntity mob) {
                mob.lookAt(EntityAnchorArgument.Anchor.EYES, client.player.getEyePosition());
                mob.setYBodyRot(mob.getYRot());
                mob.setYHeadRot(mob.getYRot());
                mob.yRotO = mob.getYRot();
                mob.xRotO = mob.getXRot();
                mob.yBodyRotO = mob.yBodyRot;
                mob.yHeadRotO = mob.yHeadRot;
            }
            client.setScreen(new BattleScreen(state));
        }
    }

    public static void reply(ru.minemod.rapbattle.Comebacks.Line line) {
        if (Minecraft.getInstance().screen instanceof BattleScreen s && s.matches(line.id())) s.reply(line);
    }

    public static void thought(BattleNetwork.Thought thought) { ThoughtBubbles.show(thought); }
    public static void freeze(ResourceLocation dimension, boolean frozen) { frozenDimension = frozen ? dimension : null; }
    public static boolean frozen(ClientLevel level) {
        return level.dimension().location().equals(frozenDimension)
            || ru.minemod.rapbattle.BattleManager.reviewing(Minecraft.getInstance().getSingleplayerServer());
    }

    @SubscribeEvent
    public static void onLogin(ClientPlayerNetworkEvent.LoggingIn event) {
        if (BattleNetwork.present(event.getConnection())) BattleNetwork.preferences(RapSettings.battleOptions());
    }

    @SubscribeEvent
    public static void onLogout(ClientPlayerNetworkEvent.LoggingOut event) {
        frozenDimension = null;
        ThoughtBubbles.clear();
    }
}
