package ru.minemod.rapbattle.client;

import net.minecraft.client.Minecraft;
import ru.minemod.rapbattle.BattleNetwork;

public final class BattleClient {
    private BattleClient() {}

    public static void show(BattleNetwork.State state) {
        Minecraft client = Minecraft.getInstance();
        if (client.level == null || client.player == null) return;
        if (client.screen instanceof BattleScreen screen && screen.matches(state.battleId())) {
            if (state.phase().equals("closed")) {
                screen.dismiss();
            } else {
                screen.update(state);
            }
        } else if (!state.phase().equals("closed") && client.player.isAlive()) {
            client.setScreen(new BattleScreen(state));
        }
    }
}
