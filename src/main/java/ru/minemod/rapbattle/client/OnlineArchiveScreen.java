package ru.minemod.rapbattle.client;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

import ru.minemod.rapbattle.OnlineArchive;

import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class OnlineArchiveScreen extends Screen {
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault());
    private final Screen parent;
    private List<OnlineArchive.Entry> rows = List.of();
    private int offset;
    private boolean loaded;
    private String status = "Читаем архив…";

    OnlineArchiveScreen(Screen parent) {
        super(Component.literal("Записи дуэлей"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        var dir = OnlineArchive.directory(minecraft.gameDirectory.toPath());
        if (!loaded) {
            loaded = true;
            CompletableFuture.supplyAsync(
                            () -> {
                                try {
                                    return OnlineArchive.list(dir);
                                } catch (Exception e) {
                                    throw new java.util.concurrent.CompletionException(e);
                                }
                            })
                    .whenComplete(
                            (entries, error) ->
                                    minecraft.execute(
                                            () -> {
                                                if (error != null)
                                                    status = "Не удалось прочитать архив.";
                                                else {
                                                    rows = entries;
                                                    status =
                                                            rows.isEmpty()
                                                                    ? "Сохранённых дуэлей пока нет."
                                                                    : "";
                                                }
                                                if (minecraft.screen == this) rebuildWidgets();
                                            }));
        }
        int w = Math.min(370, width - 20),
                x = (width - w) / 2,
                count = Math.max(1, (height - 79) / 22);
        for (int i = 0; i < count && i + offset < rows.size(); i++) {
            var e = rows.get(offset + i);
            String label =
                    DATE.format(Instant.ofEpochMilli(e.date()))
                            + "   "
                            + e.host()
                            + " × "
                            + e.guest();
            int punch = e.punchTurn();
            int rowWidth = punch < 0 ? w : w - 67;
            if (punch >= 0) addRenderableWidget(Button.builder(Component.literal("Панч ▶"), button ->
                minecraft.setScreen(new PunchScreen(this, e.quote(), e.id(), () -> {
                    byte[] wave = OnlineArchive.open(dir,e.id()).waves().get(punch);
                    try (var in = javax.sound.sampled.AudioSystem.getAudioInputStream(new java.io.ByteArrayInputStream(wave))) {
                        byte[] pcm = in.readAllBytes();
                        return PunchClip.mix(pcm,new PunchClip.Cut(punch,0,pcm.length/2),e.options().track(),e.bpm(),4+16*punch,"");
                    }
                }))).bounds(x+w-63,28+i*22,63,20).build());
            addRenderableWidget(
                    Button.builder(
                                    Component.literal(font.plainSubstrByWidth(label, rowWidth - 10)),
                                    b -> {
                                        status = "Загружаем голоса…";
                                        CompletableFuture.supplyAsync(
                                                        () -> {
                                                            try {
                                                                return OnlineArchive.open(
                                                                        dir, e.id());
                                                            } catch (Exception ex) {
                                                                throw new java.util.concurrent
                                                                        .CompletionException(ex);
                                                            }
                                                        })
                                                .whenComplete(
                                                        (r, error) ->
                                                                minecraft.execute(
                                                                        () -> {
                                                                            if (minecraft.screen
                                                                                    != this) return;
                                                                            if (error != null)
                                                                                status =
                                                                                        "Не удалось"
                                                                                            + " открыть"
                                                                                            + " запись.";
                                                                            else {
                                                                                status = "";
                                                                                minecraft.setScreen(
                                                                                        OnlineScreen
                                                                                                .replay(
                                                                                                        r,
                                                                                                        this));
                                                                            }
                                                                        }));
                                    })
                            .bounds(x, 28 + i * 22, rowWidth, 20)
                            .build());
        }
        addRenderableWidget(
                                Button.builder(
                                                Component.literal("←"),
                                                b -> {
                                                    offset = Math.max(0, offset - count);
                                                    rebuildWidgets();
                                                })
                                        .bounds(x, height - 26, 32, 20)
                                        .build())
                        .active =
                offset > 0;
        addRenderableWidget(
                                Button.builder(
                                                Component.literal("→"),
                                                b -> {
                                                    offset += count;
                                                    rebuildWidgets();
                                                })
                                        .bounds(x + 36, height - 26, 32, 20)
                                        .build())
                        .active =
                offset + count < rows.size();
        if (minecraft.player != null
                && minecraft.getConnection() != null
                && minecraft.getConnection().getCommands().getRoot().getChild("rapbattle") != null)
            addRenderableWidget(
                    Button.builder(
                                    Component.literal("Архив сервера"),
                                    b -> {
                                        minecraft.setScreen(null);
                                        minecraft.getConnection().sendCommand("rapbattle archive");
                                    })
                            .bounds(x + 73, height - 26, 106, 20)
                            .build());
        addRenderableWidget(
                Button.builder(Component.literal("Назад"), b -> onClose())
                        .bounds(x + w - 56, height - 26, 56, 20)
                        .build());
    }

    @Override
    public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override
    public void render(GuiGraphics g, int mx, int my, float delta) {
        renderBackground(g);
        g.drawCenteredString(font, title, width / 2, 9, 0xff85eeee);
        g.drawCenteredString(font, status, width / 2, height - 40, 0xffc7dae3);
        super.render(g, mx, my, delta);
    }
}
