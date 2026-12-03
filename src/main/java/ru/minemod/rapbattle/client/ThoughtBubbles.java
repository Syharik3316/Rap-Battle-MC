package ru.minemod.rapbattle.client;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.network.chat.Component;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import ru.minemod.rapbattle.BattleNetwork;

@Mod.EventBusSubscriber(modid = "rapbattle", value = Dist.CLIENT)
public final class ThoughtBubbles {
    private record Bubble(BattleNetwork.Thought message, long end) {}
    private static final Map<Integer, Bubble> BUBBLES = new HashMap<>();

    private ThoughtBubbles() {}
    static void clear() { BUBBLES.clear(); }
    static void show(BattleNetwork.Thought thought) { BUBBLES.put(thought.entity(), new Bubble(thought, Util.getMillis() + 3900)); }

    @SubscribeEvent
    public static void render(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_PARTICLES || BUBBLES.isEmpty()) return;
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) return;
        long now = Util.getMillis();
        BUBBLES.values().removeIf(bubble -> bubble.end() <= now
            || !bubble.message().dimension().equals(mc.level.dimension().location()));
        var pose = event.getPoseStack();
        Vec3 camera = event.getCamera().getPosition();
        var buffers = mc.renderBuffers().bufferSource();
        for (var bubble : BUBBLES.values()) {
            var message = bubble.message();
            var entity = mc.level.getEntity(message.entity());
            Vec3 at = entity != null && entity.isAlive() ? entity.getPosition(event.getPartialTick()).add(0, entity.getBbHeight() + .25, 0)
                : new Vec3(message.x(), message.y(), message.z());
            if (at.distanceToSqr(camera) > 28 * 28) continue;
            pose.pushPose();
            pose.translate(at.x - camera.x, at.y - camera.y, at.z - camera.z);
            pose.mulPose(event.getCamera().rotation());
            pose.scale(-.026f, -.026f, .026f);
            var lines = mc.font.split(Component.literal(message.text()), 145);
            var matrix = pose.last().pose();
            for (int i = 0; i < lines.size(); i++) {
                var line = lines.get(i);
                mc.font.drawInBatch(line, -mc.font.width(line) / 2f, -(lines.size() - i) * 10 - 5, 0xfffff3d9,
                    false, matrix, buffers, Font.DisplayMode.NORMAL, 0xe2251b33, 0xf000f0);
            }
            mc.font.drawInBatch("▾", -3, -9, 0xffc19bff, false, matrix, buffers, Font.DisplayMode.NORMAL, 0, 0xf000f0);
            pose.popPose();
        }
        buffers.endBatch();
    }
}
