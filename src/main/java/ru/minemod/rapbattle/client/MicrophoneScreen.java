package ru.minemod.rapbattle.client;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.minemod.rapbattle.RapSettings;

final class MicrophoneScreen extends Screen {
    private static final long TEST_DURATION = 5_000_000_000L;
    private final Screen parent;
    private final Supplier<RapSettings.VoiceApi> settings;
    private VoiceInput input;
    private List<String> devices;
    private String selected = RapSettings.get("voice.device", "");
    private String result = "Скажи несколько слов и проверь, двигается ли шкала.";
    private long recordingUntil;
    private boolean transcribing;
    private boolean scanning;
    private boolean choosing;
    private int page;
    private int x, y, panel;
    private Button test;

    MicrophoneScreen(Screen parent, Supplier<RapSettings.VoiceApi> settings) {
        super(Component.literal("Микрофон"));
        this.parent = parent;
        this.settings = settings;
    }

    private void changeInput(String device) {
        if (input != null) input.close();
        selected = device;
        input = new VoiceInput(device);
        input.prepare();
        recordingUntil = 0;
        transcribing = false;
    }

    @Override protected void init() {
        if (input == null) changeInput(selected);
        if (devices == null && !scanning) {
            scanning = true;
            CompletableFuture.supplyAsync(VoiceInput::microphoneNames).whenComplete((names, error) -> minecraft.execute(() -> {
                if (minecraft.screen != this) return;
                devices = error == null ? names : List.of();
                rebuildWidgets();
            }));
        }
        panel = Math.min(364, width - 18);
        x = (width - panel) / 2;
        y = Math.max(6, (height - 164) / 2);
        if (choosing) {
            deviceList();
            return;
        }
        var selector = addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(
            deviceLabel(selected) + " ▾", panel - 12)), b -> {
                choosing = true;
                page = 0;
                rebuildWidgets();
            }).bounds(x, y + 22, panel, 20).build());
        selector.setTooltip(Tooltip.create(Component.literal("Выбрать устройство ввода")));
        selector.active = devices != null;
        test = addRenderableWidget(Button.builder(Component.literal("Тест расшифровки"), b -> startTest())
            .bounds(x, y + 76, panel, 20).build());
        int half = (panel - 4) / 2;
        addRenderableWidget(Button.builder(Component.literal("Сохранить микрофон"), b -> save())
            .bounds(x, y + 145, half, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), b -> onClose())
            .bounds(x + half + 4, y + 145, half, 20).build());
    }

    private void deviceList() {
        var inputs = new ArrayList<String>();
        inputs.add("");
        inputs.addAll(devices);
        int perPage = 5, first = page * perPage;
        for (int i = first; i < Math.min(inputs.size(), first + perPage); i++) {
            String name = inputs.get(i);
            String label = (name.equals(selected) ? "✓ " : "") + deviceLabel(name);
            var item = addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, panel - 12)), b -> {
                if (!name.equals(selected)) {
                    changeInput(name);
                    result = "Скажи несколько слов и проверь шкалу.";
                }
                choosing = false;
                rebuildWidgets();
            }).bounds(x, y + 22 + (i - first) * 23, panel, 20).build());
            item.setTooltip(Tooltip.create(Component.literal(deviceLabel(name))));
        }
        addRenderableWidget(Button.builder(Component.literal("‹"), b -> { page--; rebuildWidgets(); })
            .bounds(x, y + 145, 38, 20).build()).active = page > 0;
        addRenderableWidget(Button.builder(Component.literal("›"), b -> { page++; rebuildWidgets(); })
            .bounds(x + 42, y + 145, 38, 20).build()).active = first + perPage < inputs.size();
        addRenderableWidget(Button.builder(Component.literal("Назад"), b -> onClose())
            .bounds(x + panel - 86, y + 145, 86, 20).build());
    }

    private String deviceLabel(String name) {
        return name.isEmpty() ? "Системный микрофон по умолчанию" : name;
    }

    private void startTest() {
        if (!input.status().equals("Микрофон включён")) return;
        long now = System.nanoTime();
        recordingUntil = now + TEST_DURATION;
        input.startTake(1, now, recordingUntil, 120);
        test.active = false;
    }

    @Override public void tick() {
        long now = System.nanoTime();
        if (recordingUntil != 0 && now >= recordingUntil) {
            recordingUntil = 0;
            transcribing = true;
            VoiceInput recording = input;
            result = "Отправляем пробную запись на распознавание…";
            VoiceDiagnostics.transcribe(settings, recording.finishDiagnosticRecording()).thenAccept(text ->
                minecraft.execute(() -> {
                    if (minecraft.screen != this || input != recording) return;
                    result = text;
                    transcribing = false;
                }));
        }
        if (!choosing) test.active = recordingUntil == 0 && !transcribing && input.status().equals("Микрофон включён");
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, y + 3, 0xffffe39a);
        if (choosing) {
            super.render(graphics, mouseX, mouseY, delta);
            return;
        }
        float volume = input.inputLevel();
        String label = input.status();
        if (label.equals("Микрофон недоступен")) label += " · проверь разрешения и устройство";
        else if (label.equals("Микрофон включён")) label += volume >= .006f ? " · сигнал есть" : " · ожидаем звук";
        graphics.drawString(font, font.plainSubstrByWidth(label, panel), x, y + 49, 0xffcbd9ed);
        int level = (int) (panel * Math.sqrt(volume));
        graphics.fill(x, y + 62, x + panel, y + 70, 0xff222636);
        if (level > 0) graphics.fill(x, y + 62, x + level, y + 70, volume > .95f ? 0xffff957e : 0xff7be5ab);
        String feedback = recordingUntil == 0 ? result
            : "Говори… " + Math.max(1, (long) Math.ceil((recordingUntil - System.nanoTime()) / 1e9)) + " с";
        var lines = font.split(Component.literal(feedback), panel);
        for (int i = 0; i < Math.min(4, lines.size()); i++)
            graphics.drawString(font, lines.get(i), x, y + 103 + i * 10, 0xffe6edf7);
        super.render(graphics, mouseX, mouseY, delta);
    }

    private void save() {
        try {
            RapSettings.saveMicrophone(selected);
            onClose();
        } catch (IOException error) {
            result = "Не удалось сохранить выбранный микрофон.";
        }
    }

    @Override public void onClose() {
        if (choosing) {
            choosing = false;
            rebuildWidgets();
        } else minecraft.setScreen(parent);
    }
    @Override public void removed() { if (input != null) input.close(); }
}
