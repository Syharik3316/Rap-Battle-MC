package ru.minemod.rapbattle.client;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

final class PunchPlayer {
    interface Source { byte[] load() throws IOException; }

    private final CompletableFuture<byte[]> clip;
    private BattleReplayVoice playback;
    private boolean closed;

    PunchPlayer(Source source) {
        clip = CompletableFuture.supplyAsync(() -> {
            try {
                return source.load();
            } catch (IOException error) {
                throw new UncheckedIOException(error);
            }
        });
    }

    CompletableFuture<byte[]> clip() { return clip; }

    Button button(int width) {
        var button = new StageButton(0, 0, width, 15, "Готовим панч…", 0xff8fe8ff, b -> listen());
        button.active = false;
        clip.whenComplete((audio, error) -> Minecraft.getInstance().execute(() -> {
            button.active = error == null;
            button.setMessage(Component.literal(error == null ? "▶ Послушать панч" : "Панч недоступен"));
        }));
        return button;
    }

    private void listen() {
        if (closed) return;
        if (playback != null) playback.close();
        playback = new BattleReplayVoice(List.of(clip.join()));
        playback.play(0, 0);
    }

    void close() {
        closed = true;
        if (playback != null) playback.close();
    }
}
