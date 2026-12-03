package ru.minemod.rapbattle.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.ServerGamePacketListenerImpl;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.minemod.rapbattle.BattleManager;

@Mixin(ServerGamePacketListenerImpl.class)
abstract class PlayerMovementMixin {
    @Inject(method = {"handleMovePlayer", "m_7185_", "handleMoveVehicle", "m_5659_"},
        at = @At("HEAD"), cancellable = true, remap = false)
    private void rapbattle$holdPlayers(CallbackInfo callback) {
        ServerPlayer player = ((ServerGamePacketListenerImpl) (Object) this).player;
        if (player.server.isSameThread() && BattleManager.frozen(player.serverLevel())) callback.cancel();
    }
}
