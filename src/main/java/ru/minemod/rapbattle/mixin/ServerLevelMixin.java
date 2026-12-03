package ru.minemod.rapbattle.mixin;

import java.util.function.BooleanSupplier;
import net.minecraft.server.level.ServerLevel;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;
import ru.minemod.rapbattle.BattleManager;

@Mixin(ServerLevel.class)
abstract class ServerLevelMixin {
    @Inject(method = {"tick", "m_8793_"}, at = @At("HEAD"), cancellable = true, remap = false)
    private void rapbattle$holdWorld(BooleanSupplier time, CallbackInfo callback) {
        if (BattleManager.frozen((ServerLevel) (Object) this)) callback.cancel();
    }
}
