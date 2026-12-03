package ru.minemod.rapbattle;

import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.loading.FMLPaths;
import ru.minemod.rapbattle.client.JudgeSettingsScreen;

@Mod(RapBattle.ID)
public final class RapBattle {
    public static final String ID = "rapbattle";

    public RapBattle() {
        RapSettings.load(FMLPaths.CONFIGDIR.get());
        BattleNetwork.register();
        MinecraftForge.EVENT_BUS.register(BattleManager.class);
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> JudgeSettingsScreen::register);
    }
}
