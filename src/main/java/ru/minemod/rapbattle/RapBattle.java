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
    public static final boolean SERVER_EDITION = RapBattle.class.getResource("/rapbattle-server.marker") != null;

    static boolean online(net.minecraft.server.MinecraftServer server) {
        return SERVER_EDITION && server.isDedicatedServer();
    }

    static boolean enabled(net.minecraft.server.MinecraftServer server) {
        return online(server) || (!server.isDedicatedServer() && !server.isPublished());
    }

    public RapBattle() {
        if (!SERVER_EDITION && net.minecraftforge.fml.loading.FMLEnvironment.dist == Dist.DEDICATED_SERVER) return;
        RapSettings.load(FMLPaths.CONFIGDIR.get());
        BattleNetwork.register();
        OnlineNetwork.register();
        MinecraftForge.EVENT_BUS.register(BattleManager.class);
        if (SERVER_EDITION) {
            MinecraftForge.EVENT_BUS.register(OnlineDuels.class);
            MinecraftForge.EVENT_BUS.register(ServerRecordings.class);
        }
        DistExecutor.unsafeRunWhenOn(Dist.CLIENT, () -> JudgeSettingsScreen::register);
    }
}
