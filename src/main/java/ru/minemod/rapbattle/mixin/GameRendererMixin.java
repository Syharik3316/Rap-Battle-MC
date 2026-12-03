package ru.minemod.rapbattle.mixin;

import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.GameRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;
import ru.minemod.rapbattle.client.BattleClient;

@Mixin(GameRenderer.class)
abstract class GameRendererMixin {
    @Unique private float rapbattle$heldFrame = Float.NaN;

    @ModifyVariable(method = {"renderLevel", "m_109089_"}, at = @At("HEAD"), argsOnly = true, ordinal = 0, remap = false)
    private float rapbattle$worldFrame(float partialTick) {
        var level = Minecraft.getInstance().level;
        if (level != null && BattleClient.frozen(level)) {
            // Ticks stopped between two poses. Replaying the fraction every 50 ms shakes the camera.
            if (Float.isNaN(rapbattle$heldFrame)) rapbattle$heldFrame = partialTick;
            return rapbattle$heldFrame;
        }
        rapbattle$heldFrame = Float.NaN;
        return partialTick;
    }
}
