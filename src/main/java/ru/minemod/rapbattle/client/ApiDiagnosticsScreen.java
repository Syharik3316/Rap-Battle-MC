package ru.minemod.rapbattle.client;

import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import ru.minemod.rapbattle.BattleJudge;
import ru.minemod.rapbattle.JudgeProfile;
import ru.minemod.rapbattle.RapSettings;

final class ApiDiagnosticsScreen extends Screen {
    private final Screen parent;
    private final JudgeProfile profile;
    private final String key;
    private final Supplier<RapSettings.VoiceApi> whisper;
    private boolean started;
    private String judgeStatus = "Проверяем вердикт по пробному куплету…";
    private String whisperStatus = "Проверяем ответ на пробный WAV…";
    private int panel, x, y;

    ApiDiagnosticsScreen(Screen parent, JudgeProfile profile, String key, Supplier<RapSettings.VoiceApi> whisper) {
        super(Component.literal("Тест API"));
        this.parent = parent;
        this.profile = profile;
        this.key = key;
        this.whisper = whisper;
    }

    @Override protected void init() {
        panel = Math.min(364, width - 18);
        x = (width - panel) / 2;
        y = Math.max(6, (height - 152) / 2);
        addRenderableWidget(Button.builder(Component.literal("Назад"), b -> onClose())
            .bounds(x, y + 125, panel, 20).build());
        if (started) return;
        started = true;
        judgeTest().thenAccept(result -> minecraft.execute(() -> judgeStatus = result));
        VoiceDiagnostics.testApi(whisper).thenAccept(result -> minecraft.execute(() -> whisperStatus = result));
    }

    private CompletableFuture<String> judgeTest() {
        if (profile.mode() == JudgeProfile.Mode.RULES) return CompletableFuture.completedFuture("Пропущен · выбран резервный судья");
        if (profile.model().isBlank()) return CompletableFuture.completedFuture("Укажи название модели судьи");
        try {
            profile.address();
            return BattleJudge.testConnection(profile, key);
        } catch (IllegalArgumentException invalid) {
            return CompletableFuture.completedFuture(invalid.getMessage());
        }
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, y + 3, 0xffffe39a);
        drawResult(graphics, "Судья", judgeStatus, y + 23);
        drawResult(graphics, "Whisper", whisperStatus, y + 66);
        graphics.drawString(font, font.plainSubstrByWidth("Чтобы проверить свою речь, открой «Микрофон».", panel),
            x, y + 110, 0xffcbd9ed);
        super.render(graphics, mouseX, mouseY, delta);
    }

    private void drawResult(GuiGraphics graphics, String label, String status, int top) {
        graphics.drawString(font, label, x, top, 0xff8fe8ff);
        boolean success = status.startsWith("Вердикт получен") || status.equals("Подключение работает");
        var lines = font.split(Component.literal(status), panel);
        for (int i = 0; i < Math.min(2, lines.size()); i++)
            graphics.drawString(font, lines.get(i), x, top + 13 + i * 10, success ? 0xffabff88 : 0xffe6edf7);
    }

    @Override public void onClose() { minecraft.setScreen(parent); }
}
