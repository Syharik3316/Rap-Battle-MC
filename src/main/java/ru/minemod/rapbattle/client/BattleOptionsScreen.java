package ru.minemod.rapbattle.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.minemod.rapbattle.BattleTimeline;
import ru.minemod.rapbattle.BattleNetwork;
import ru.minemod.rapbattle.RapSettings;

final class BattleOptionsScreen extends Screen {
    private static final String[] TIERS = {"Лёгкая", "Средняя", "Сложная"};
    private static final BattleRecord.Track AUTO = new BattleRecord.Track("", "", "", 0);
    private final Screen parent;
    private final String[] choices = new String[3];
    private boolean freestyle;
    private boolean recording;
    private BattleRecord preview;
    private long previewUntil;
    private String status = "";
    private int top;

    BattleOptionsScreen(Screen parent) {
        super(Component.literal("Rap Battle · Музыка и записи"));
        this.parent = parent;
        var saved = RapSettings.battleOptions();
        freestyle = saved.freestyle();
        recording = saved.recording();
        for (int i = 0; i < choices.length; i++) choices[i] = saved.track(i + 1);
    }

    @Override protected void init() {
        top = Math.max(4, (height - 186) / 2);
        int panel = Math.min(406, width - 18);
        int x = (width - panel) / 2;
        var music = BattleRecord.catalog();
        for (int i = 0; i < 3; i++) {
            int tier = i;
            int y = top + 36 + i * 31;
            var tracks = new ArrayList<BattleRecord.Track>(List.of(AUTO));
            for (var beat : BattleTimeline.tracks(tier + 1)) {
                music.stream().filter(track -> track.id().equals(beat.id())).findFirst().ifPresent(tracks::add);
            }
            var choice = tracks.stream().filter(track -> track.id().equals(choices[tier])).findFirst().orElse(AUTO);
            var cycle = addRenderableWidget(CycleButton.<BattleRecord.Track>builder(track -> Component.literal(track == AUTO
                ? "Автовыбор" : font.plainSubstrByWidth(track.label(), panel - 89)))
                .withValues(tracks).withInitialValue(choice).displayOnlyValue()
                .create(x, y, panel - 70, 18, Component.literal(TIERS[tier]), (button, value) -> choices[tier] = value.id()));
            var sample = addRenderableWidget(Button.builder(Component.literal("Послушать"), button -> {
                BattleRecord.Track track = cycle.getValue();
                if (track == AUTO) track = tracks.get(1 + java.util.concurrent.ThreadLocalRandom.current().nextInt(tracks.size() - 1));
                stopPreview();
                preview = new BattleRecord(track.id(), track.bpm());
                preview.start();
                previewUntil = System.nanoTime() + 14_000_000_000L;
                status = track.label();
            }).bounds(x + panel - 66, y, 66, 18).build());
            sample.active = tracks.size() > 1;
        }
        int half = (panel - 6) / 2;
        addRenderableWidget(CycleButton.<Boolean>builder(value -> Component.literal(value ? "Полный фристайл" : "Со словами"))
            .withValues(false, true).withInitialValue(freestyle).displayOnlyValue()
            .create(x, top + 119, half, 20, Component.literal("Фристайл"), (button, value) -> freestyle = value));
        addRenderableWidget(CycleButton.onOffBuilder().withInitialValue(recording)
            .create(x + half + 6, top + 119, panel - half - 6, 20, Component.literal("Сохранять баттлы"),
                (button, value) -> recording = value));
        int third = (panel - 8) / 3;
        addRenderableWidget(Button.builder(Component.literal("Сохранить"), button -> save())
            .bounds(x, top + 161, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Архив"), button -> minecraft.setScreen(new BattleArchiveScreen(this)))
            .bounds(x + third + 4, top + 161, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
            .bounds(x + 2 * (third + 4), top + 161, third, 20).build());
    }

    private void save() {
        try {
            var options = new RapSettings.BattleOptions(freestyle, recording, choices[0], choices[1], choices[2]);
            RapSettings.saveBattleOptions(options);
            if (minecraft.getConnection() != null && BattleNetwork.present(minecraft.getConnection().getConnection())) BattleNetwork.preferences(options);
            onClose();
        } catch (IOException error) {
            status = "Не удалось записать настройки.";
        }
    }

    private void stopPreview() {
        if (preview != null) preview.stop();
        preview = null;
    }

    @Override public void tick() {
        if (preview != null && System.nanoTime() >= previewUntil) stopPreview();
    }

    @Override public void removed() { stopPreview(); }
    @Override public void onClose() { minecraft.setScreen(parent); }

    @Override public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        renderBackground(g);
        g.drawCenteredString(font, title, width / 2, top + 5, 0xffffe39a);
        int x = (width - Math.min(406, width - 18)) / 2;
        for (int i = 0; i < 3; i++) g.drawString(font, TIERS[i], x, top + 25 + i * 31, 0xffdcecf2);
        g.drawCenteredString(font, font.plainSubstrByWidth(status, width - 20), width / 2, top + 147, 0xffa5ddf6);
        super.render(g, mouseX, mouseY, delta);
    }
}
