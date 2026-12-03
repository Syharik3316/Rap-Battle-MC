package ru.minemod.rapbattle.mixin;

import java.util.function.BooleanSupplier;
import net.minecraft.client.multiplayer.ClientLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.minemod.rapbattle.client.BattleClient;

@Mixin(ClientLevel.class)
abstract class ClientLevelMixin {
    @Inject(method = {"tick", "m_104726_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void rapbattle$holdClock(BooleanSupplier time, CallbackInfo callback) {
        if (BattleClient.frozen((ClientLevel) (Object) this)) callback.cancel();
    }

    @Inject(method = {"tickEntities", "m_104804_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void rapbattle$holdEntities(CallbackInfo callback) {
        if (BattleClient.frozen((ClientLevel) (Object) this)) callback.cancel();
    }
}
