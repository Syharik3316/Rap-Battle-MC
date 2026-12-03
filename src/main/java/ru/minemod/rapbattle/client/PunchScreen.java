package ru.minemod.rapbattle.client;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class PunchScreen extends Screen {
    private final Screen parent;
    private final String quote;
    private final UUID battle;
    private final Callable<byte[]> loader;
    private byte[] wav;
    private boolean loading, saving;
    private BattleReplayVoice playback;
    private String status = "Готовим фрагмент…";

    PunchScreen(Screen parent, String quote, UUID battle, Callable<byte[]> loader) {
        super(Component.literal("Коронная строчка"));
        this.parent = parent;
        this.quote = quote;
        this.battle = battle;
        this.loader = loader;
    }

    @Override protected void init() {
        int w = Math.min(290,width - 18), x = (width - w)/2, half = (w-4)/2;
        if (!loading) {
            loading = true;
            CompletableFuture.supplyAsync(() -> {
                try { return loader.call(); } catch (Exception e) { throw new java.util.concurrent.CompletionException(e); }
            }).whenComplete((audio,error) -> minecraft.execute(() -> {
                if (minecraft.screen != this) return;
                wav = audio;
                status = error == null ? "" : "Не удалось открыть фрагмент";
                if (wav != null) listen();
                rebuildWidgets();
            }));
        }
        addRenderableWidget(Button.builder(Component.literal("Послушать"), b -> listen()).bounds(x,height-53,half,20).build()).active = wav != null;
        addRenderableWidget(Button.builder(Component.literal("Сохранить WAV"), b -> export()).bounds(x+half+4,height-53,half,20).build()).active = wav != null && !saving;
        addRenderableWidget(Button.builder(Component.literal("Назад"), b -> onClose()).bounds(x,height-29,w,20).build());
    }

    private void listen() {
        if (playback != null) playback.close();
        playback = new BattleReplayVoice(List.of(wav));
        playback.play(0,0);
    }

    private void export() {
        saving = true;
        rebuildWidgets();
        Path dir = minecraft.gameDirectory.toPath().resolve("rapbattle-recordings/highlights");
        CompletableFuture.runAsync(() -> {
            try {
                Files.createDirectories(dir);
                Path temp = Files.createTempFile(dir,"clip-", ".tmp");
                try {
                    Files.write(temp,wav);
                    Files.move(temp,dir.resolve(battle + ".wav"),StandardCopyOption.REPLACE_EXISTING);
                } finally { Files.deleteIfExists(temp); }
            } catch (java.io.IOException e) { throw new java.io.UncheckedIOException(e); }
        }).whenComplete((v,error) -> minecraft.execute(() -> {
            saving = false;
            status = error == null ? "Сохранено в rapbattle-recordings/highlights" : "Не удалось сохранить WAV";
            if (minecraft.screen == this) rebuildWidgets();
        }));
    }

    @Override public void removed() { if (playback != null) playback.close(); }
    @Override public void onClose() { minecraft.setScreen(parent); }
    @Override public void render(GuiGraphics g, int x, int y,float delta) {
        renderBackground(g);
        g.drawCenteredString(font,title,width/2,18,0xff85eeee);
        var lines = font.split(Component.literal("«" + quote + "»"),Math.min(width - 28,330));
        int top = (height - 44 - lines.size()*12)/2;
        for (var line : lines) { g.drawCenteredString(font,line,width/2,top,0xffffe7b5); top += 12; }
        g.drawCenteredString(font,status,width/2,height-69,0xffa9c5cc);
        super.render(g,x,y,delta);
    }
}
