package ru.minemod.rapbattle.client;

import java.io.IOException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class BattleArchiveScreen extends Screen {
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM HH:mm").withZone(ZoneId.systemDefault());
    private final Screen parent;
    private List<BattleArchive.Entry> entries = List.of();
    private boolean loading = true;
    private boolean requested;
    private int offset;
    private String status = "";

    BattleArchiveScreen(Screen parent) {
        super(Component.literal("Rap Battle · Архив"));
        this.parent = parent;
    }

    @Override protected void init() {
        if (!requested) {
            requested = true;
            CompletableFuture.supplyAsync(() -> {
                try { return BattleArchive.list(); }
                catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
            }).whenComplete((list, error) -> minecraft.execute(() -> {
                loading = false;
                if (error == null) entries = list;
                else status = "Не удалось открыть папку записей.";
                if (minecraft.screen == this) init();
            }));
        }
        clearWidgets();
        addRenderableWidget(Button.builder(Component.literal("Дуэли →"), b -> minecraft.setScreen(new OnlineArchiveScreen(this)))
            .bounds(width - 76, 3, 70, 18).build());
        int panel = Math.min(410, width - 20);
        int x = (width - panel) / 2;
        int rows = Math.max(1, (height - 66) / 23);
        offset = Math.min(offset, Math.max(0, entries.size() - rows));
        for (int i = 0; i < rows && i + offset < entries.size(); i++) {
            var entry = entries.get(i + offset);
            String label = DATE.format(Instant.ofEpochMilli(entry.recordedAt())) + " · " + entry.state().mobName()
                + switch (entry.state().phase()) {
                    case "won" -> "  ✓";
                    case "closed" -> "  · прерван";
                    default -> "  · поражение";
                };
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, panel - (entry.highlight() ? 77 : 10))),
                button -> play(entry)).bounds(x, 26 + i * 23, panel - (entry.highlight() ? 68 : 0), 20).build());
            if (entry.highlight()) addRenderableWidget(Button.builder(Component.literal("Панч ▶"), button ->
                minecraft.setScreen(new PunchScreen(this, entry.state().quote(), entry.state().battleId(), () -> BattleArchive.punch(entry))))
                .bounds(x + panel - 64,26 + i*23,64,20).build());
        }
        addRenderableWidget(Button.builder(Component.literal("↑"), button -> { offset = Math.max(0, offset - rows); init(); })
            .bounds(x, height - 24, 34, 20).build()).active = offset > 0;
        addRenderableWidget(Button.builder(Component.literal("↓"), button -> { offset += rows; init(); })
            .bounds(x + 38, height - 24, 34, 20).build()).active = offset + rows < entries.size();
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
            .bounds(x + panel - 72, height - 24, 72, 20).build());
    }

    private void play(BattleArchive.Entry entry) {
        var local = minecraft.getSingleplayerServer();
        if (minecraft.level != null && (local == null || local.isPublished())) {
            status = "Для повтора открой архив из главного меню.";
            return;
        }
        status = "Загружаем запись…";
        CompletableFuture.supplyAsync(() -> {
            try { return BattleArchive.open(entry); }
            catch (IOException failure) { throw new java.io.UncheckedIOException(failure); }
        }).whenComplete((replay, error) -> minecraft.execute(() -> {
            if (minecraft.screen != this) return;
            status = error == null ? "" : "Не удалось загрузить запись.";
            if (replay != null) minecraft.setScreen(new BattleScreen(entry.state(), replay, this));
        }));
    }

    @Override public void onClose() { minecraft.setScreen(parent); }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        renderBackground(g);
        g.drawCenteredString(font, title, width / 2, 8, 0xffffe39a);
        String message = loading ? "Загрузка…" : !status.isEmpty() ? status : entries.isEmpty() ? "Сохранённых баттлов пока нет." : "";
        if (!message.isEmpty()) g.drawCenteredString(font, message, width / 2, height - 36, 0xffa5ddf6);
        super.render(g, mouseX, mouseY, delta);
    }
}
