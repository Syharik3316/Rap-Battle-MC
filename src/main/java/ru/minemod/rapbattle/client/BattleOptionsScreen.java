package ru.minemod.rapbattle.client;

import java.io.IOException;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.minemod.rapbattle.BattleTimeline;
import ru.minemod.rapbattle.BattleNetwork;
import ru.minemod.rapbattle.RapSettings;

final class BattleOptionsScreen extends TrackMenuScreen {
    private final Screen parent;
    private final String[] choices = new String[3];
    private boolean freestyle;
    private boolean recording, comebacks;
    private String status = "";
    private int top;

    BattleOptionsScreen(Screen parent) {
        super(Component.literal("Rap Battle · Музыка и записи"));
        this.parent = parent;
        var saved = RapSettings.battleOptions();
        freestyle = saved.freestyle();
        recording = saved.recording();
        comebacks = saved.comebacks();
        for (int i = 0; i < choices.length; i++) choices[i] = saved.track(i + 1);
    }

    @Override protected void initPanel() {
        top = Math.max(4, (height - 211) / 2);
        int panel = Math.min(406, width - 18);
        int x = (width - panel) / 2;
        for (int i = 0; i < 3; i++) {
            int tier = i;
            int y = top + 36 + i * 31;
            String id = choices[tier];
            String label = "Каталог · " + trackLabel(id);
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, panel - 126)),
                b -> openCatalogue(tier + 1, id)).bounds(x, y, panel - 116, 18).build());
            addRenderableWidget(Button.builder(Component.literal("Слушать"), b -> {
                var tracks = BattleTimeline.tracks(tier + 1);
                var beat = tracks.stream().filter(t -> t.id().equals(id)).findFirst().orElseGet(
                    () -> tracks.get(java.util.concurrent.ThreadLocalRandom.current().nextInt(tracks.size())));
                playSample(beat.id(), beat.bpm());
                status = trackLabel(beat.id());
            }).bounds(x + panel - 112, y, 62, 18).build());
            addRenderableWidget(Button.builder(Component.literal("Авто"), b -> {
                selectTrack(tier + 1, "");
                rebuildWidgets();
            }).bounds(x + panel - 46, y, 46, 18).build()).active = !id.isEmpty();
        }
        int half = (panel - 6) / 2;
        addRenderableWidget(CycleButton.<Boolean>builder(value -> Component.literal(value ? "Полный фристайл" : "Со словами"))
            .withValues(false, true).withInitialValue(freestyle).displayOnlyValue()
            .create(x, top + 119, half, 20, Component.literal("Фристайл"), (button, value) -> freestyle = value));
        addRenderableWidget(CycleButton.onOffBuilder().withInitialValue(recording)
            .create(x + half + 6, top + 119, panel - half - 6, 20, Component.literal("Сохранять баттлы"),
                (button, value) -> recording = value));
        addRenderableWidget(CycleButton.onOffBuilder().withInitialValue(comebacks)
            .create(x, top + 142, half, 20, Component.literal("Ответки мобов"), (button, value) -> comebacks = value));
        addRenderableWidget(Button.builder(Component.literal("Тренировка"), button -> minecraft.setScreen(new PracticeScreen(this, choices, freestyle)))
            .bounds(x + half + 6, top + 142, panel - half - 6, 20).build());
        int third = (panel - 8) / 3;
        addRenderableWidget(Button.builder(Component.literal("Сохранить"), button -> save())
            .bounds(x, top + 184, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Архив"), button -> minecraft.setScreen(new BattleArchiveScreen(this)))
            .bounds(x + third + 4, top + 184, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
            .bounds(x + 2 * (third + 4), top + 184, third, 20).build());
    }

    private void save() {
        try {
            var options = new RapSettings.BattleOptions(freestyle, recording, comebacks, choices[0], choices[1], choices[2]);
            RapSettings.saveBattleOptions(options);
            if (minecraft.getConnection() != null && BattleNetwork.present(minecraft.getConnection().getConnection())) BattleNetwork.preferences(options);
            onClose();
        } catch (IOException error) {
            status = "Не удалось записать настройки.";
        }
    }

    @Override protected void selectTrack(int tier, String id) {
        stopSample();
        choices[tier - 1] = id;
        status = trackLabel(id);
    }

    @Override public void onClose() {
        if (!backFromCatalogue()) minecraft.setScreen(parent);
    }

    @Override protected void renderPanel(GuiGraphics g, int mouseX, int mouseY, float delta) {
        renderBackground(g);
        g.drawCenteredString(font, title, width / 2, top + 5, 0xffffe39a);
        int x = (width - Math.min(406, width - 18)) / 2;
        for (int i = 0; i < 3; i++) g.drawString(font, TIERS.get(i), x, top + 25 + i * 31, 0xffdcecf2);
        g.drawCenteredString(font, font.plainSubstrByWidth(status, width - 20), width / 2, top + 170, 0xffa5ddf6);
    }
}
