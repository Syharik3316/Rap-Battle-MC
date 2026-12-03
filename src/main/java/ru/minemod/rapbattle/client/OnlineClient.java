package ru.minemod.rapbattle.client;

import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ClientPlayerNetworkEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

import ru.minemod.rapbattle.*;

import java.io.ByteArrayOutputStream;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

@Mod.EventBusSubscriber(modid = "rapbattle", value = Dist.CLIENT)
public final class OnlineClient {
    private static UUID downloading;
    private static int expected;
    private static ByteArrayOutputStream bytes;

    public static void view(OnlineNetwork.View v) {
        var mc = Minecraft.getInstance();
        if (mc.level == null || mc.player == null) return;
        if (mc.screen instanceof OnlineScreen s && s.matches(v.id())) s.update(v);
        else if (v.phase() == OnlineNetwork.Phase.INVITE) mc.setScreen(new OnlineScreen(v));
    }

    public static void audio(OnlineNetwork.Sound sound) {
        if (Minecraft.getInstance().screen instanceof OnlineScreen s && s.matches(sound.id()))
            s.receive(sound);
    }

    public static void download(OnlineNetwork.Download d) {
        if (d.size() < 1
                || d.size() > OnlineArchive.MAX_FILE
                || d.offset() < 0
                || d.data().length == 0) return;
        if (d.offset() == 0) {
            downloading = d.id();
            expected = d.size();
            bytes = new ByteArrayOutputStream(expected);
        }
        if (!d.id().equals(downloading)
                || d.size() != expected
                || d.offset() != bytes.size()
                || d.data().length > expected - bytes.size()) return;
        bytes.writeBytes(d.data());
        if (bytes.size() != expected) return;
        byte[] file = bytes.toByteArray();
        bytes = null;
        downloading = null;
        var mc = Minecraft.getInstance();
        var dir = OnlineArchive.directory(mc.gameDirectory.toPath());
        var connection = mc.getConnection();
        CompletableFuture.runAsync(
                () -> {
                    try {
                        OnlineArchive.store(dir, d.id(), file);
                        mc.execute(
                                () -> {
                                    if (connection != null && mc.getConnection() == connection)
                                        OnlineNetwork.toServer(new OnlineNetwork.Saved(d.id()));
                                    if (mc.screen instanceof OnlineScreen screen && screen.matches(d.id()))
                                        screen.recordingSaved(dir, d.id());
                                    notice("Запись дуэли сохранена в архиве.");
                                });
                    } catch (Exception e) {
                        mc.execute(() -> notice("Не удалось сохранить запись дуэли."));
                    }
                });
    }

    public static void admin(JudgeProfile profile) {
        var mc = Minecraft.getInstance();
        mc.setScreen(new JudgeSettingsScreen(mc.screen, profile));
    }

    public static void notice(String text) {
        var mc = Minecraft.getInstance();
        if (mc.screen instanceof JudgeSettingsScreen settings) settings.serverNotice(text);
        if (mc.player != null) mc.player.displayClientMessage(Component.literal(text), false);
    }

    @SubscribeEvent
    public static void logout(ClientPlayerNetworkEvent.LoggingOut event) {
        downloading = null;
        bytes = null;
    }

    private OnlineClient() {}
}
