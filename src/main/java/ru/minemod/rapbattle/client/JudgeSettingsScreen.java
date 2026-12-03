package ru.minemod.rapbattle.client;

import java.io.IOException;
import java.util.EnumMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.OptionsScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.ConfigScreenHandler;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.ModLoadingContext;
import net.minecraftforge.fml.common.Mod;
import ru.minemod.rapbattle.JudgeProfile;
import ru.minemod.rapbattle.BattleJudge;
import ru.minemod.rapbattle.JudgeProfile.Connection;
import ru.minemod.rapbattle.JudgeProfile.Mode;
import ru.minemod.rapbattle.RapBattle;
import ru.minemod.rapbattle.RapSettings;

@Mod.EventBusSubscriber(modid = RapBattle.ID, value = Dist.CLIENT)
public final class JudgeSettingsScreen extends Screen {
    private record Draft(String endpoint, String model, String keyEnv, String key) {}

    private final Screen parent;
    private final EnumMap<Connection, Draft> drafts = new EnumMap<>(Connection.class);
    private Mode mode;
    private Connection connection;
    private CycleButton<Connection> service;
    private EditBox endpoint;
    private EditBox model;
    private EditBox keyEnv;
    private EditBox key;
    private String error = "";
    private int left;
    private int top;
    private int panelWidth;

    public static void register() {
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
            () -> new ConfigScreenHandler.ConfigScreenFactory(JudgeSettingsScreen::new));
    }

    @SubscribeEvent
    public static void addOptionsButton(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof OptionsScreen options)) return;
        event.addListener(Button.builder(Component.literal("Rap Battle"),
            button -> Minecraft.getInstance().setScreen(new JudgeSettingsScreen(options)))
            .bounds(options.width - 98, 6, 92, 18).build());
    }

    private JudgeSettingsScreen(Screen parent) {
        super(Component.literal("Rap Battle · Судья"));
        this.parent = parent;
        JudgeProfile settings = RapSettings.judgeProfile();
        mode = settings.mode();
        connection = settings.connection();
        drafts.put(connection, new Draft(settings.endpoint(), settings.model(), settings.keyEnv(),
            RapSettings.judgeSessionKey(settings)));
    }

    @Override protected void init() {
        if (endpoint != null) drafts.put(connection, readDraft());
        panelWidth = Math.min(384, width - 18);
        left = (width - panelWidth) / 2;
        top = Math.max(4, (height - 205) / 2);
        int first = Math.min(152, panelWidth / 2);
        int half = (panelWidth - 8) / 2;
        addRenderableWidget(CycleButton.<Mode>builder(value -> Component.literal(value.label()))
            .withValues(Mode.values()).withInitialValue(mode).displayOnlyValue()
            .create(left, top + 20, first, 20, Component.literal("Режим судьи"), (button, value) -> {
                mode = value;
                error = "";
                refreshControls();
            }));
        service = addRenderableWidget(CycleButton.<Connection>builder(value -> Component.literal(value.label()))
            .withValues(Connection.values()).withInitialValue(connection).displayOnlyValue()
            .create(left + first + 8, top + 20, panelWidth - first - 8, 20,
                Component.literal("Подключение"), (button, value) -> {
                    if (connection == value) return;
                    drafts.put(connection, readDraft());
                    connection = value;
                    setDraft();
                    error = "";
                }));
        endpoint = field(left, top + 67, panelWidth, "URL обработчика", 512);
        model = field(left, top + 103, half, "Имя модели", 128);
        keyEnv = field(left + half + 8, top + 103, panelWidth - half - 8, "Переменная окружения", 128);
        key = field(left, top + 139, panelWidth, "API-ключ на этот сеанс", 512);
        key.setFormatter((text, start) -> FormattedCharSequence.forward("•".repeat(text.length()), Style.EMPTY));
        setDraft();
        refreshControls();

        int third = (panelWidth - 8) / 3;
        addRenderableWidget(Button.builder(Component.literal("Сохранить"), button -> save())
            .bounds(left, top + 178, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Тест API"), this::test)
            .bounds(left + third + 4, top + 178, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
            .bounds(left + 2 * (third + 4), top + 178, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Музыка и записи"), button ->
            minecraft.setScreen(new BattleOptionsScreen(this)))
            .bounds(Math.max(4, width - 122), 4, 118, 18).build());
    }

    private EditBox field(int x, int y, int width, String label, int limit) {
        var field = new EditBox(font, x, y, width, 18, Component.literal(label));
        field.setMaxLength(limit);
        field.setResponder(value -> error = "");
        return addRenderableWidget(field);
    }

    private Draft readDraft() {
        return new Draft(endpoint.getValue(), model.getValue(), keyEnv.getValue(), key.getValue());
    }

    private void setDraft() {
        Draft next = drafts.computeIfAbsent(connection, entry -> new Draft(entry.defaultEndpoint(),
            entry.defaultModel(), "RAPBATTLE_JUDGE_KEY", ""));
        endpoint.setValue(next.endpoint());
        model.setValue(next.model());
        keyEnv.setValue(next.keyEnv());
        key.setValue(next.key());
    }

    private void refreshControls() {
        boolean usesLlm = mode != Mode.RULES;
        service.active = usesLlm;
        for (EditBox field : new EditBox[] {endpoint, model, keyEnv, key}) {
            field.active = usesLlm;
            field.setEditable(usesLlm);
        }
    }

    private void save() {
        Draft draft = readDraft();
        try {
            var profile = profile(draft);
            RapSettings.saveJudge(profile, draft.key().strip());
            onClose();
        } catch (IllegalArgumentException invalid) {
            error = invalid.getMessage();
        } catch (IOException failure) {
            error = "Не удалось записать настройки Rap Battle.";
        }
    }

    private JudgeProfile profile(Draft draft) {
        return new JudgeProfile(mode, connection, draft.endpoint().strip(), draft.model().strip(), draft.keyEnv().strip());
    }

    private void test(Button button) {
        if (mode == Mode.RULES) {
            error = "Выбери режим с LLM для проверки API.";
            return;
        }
        Draft draft = readDraft();
        var profile = profile(draft);
        if (profile.model().isBlank()) {
            error = "Укажи название модели.";
            return;
        }
        try {
            profile.address();
        } catch (IllegalArgumentException invalid) {
            error = invalid.getMessage();
            return;
        }
        button.active = false;
        error = "Подключаемся к модели…";
        BattleJudge.testConnection(profile, draft.key().strip()).thenAccept(result -> minecraft.execute(() -> {
            error = result;
            button.active = true;
        }));
    }

    @Override public void onClose() {
        minecraft.setScreen(parent);
    }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, top + 3, 0xffffe39a);
        String details = switch (mode) {
            case FAST -> "До 15 с · короткий ответ модели";
            case BALANCED -> "До 35 с · ритм, рифмы и панчи";
            case ACCURATE -> "До 55 с · сравнение по раундам";
            case RULES -> "Ритм, рифмы и повторы · без запросов к LLM";
        };
        label(graphics, details, left, top + 44, 0xff9fddf6);
        label(graphics, "URL обработчика", left, top + 56, 0xffe6edf7);
        label(graphics, "Имя модели", left, top + 92, 0xffe6edf7);
        label(graphics, "Переменная окружения", keyEnv.getX(), top + 92, 0xffe6edf7);
        label(graphics, "API-ключ до закрытия игры", left, top + 128, 0xffe6edf7);
        boolean remote = minecraft.getConnection() != null && !minecraft.hasSingleplayerServer();
        String hint = remote ? "Для сетевого баттла судью настраивает сервер."
            : "Настройки применятся в следующем баттле.";
        label(graphics, error.isEmpty() ? hint : error, left, top + 163,
            error.startsWith("Модель ответила") ? 0xffa6ff82 : error.isEmpty() ? 0xffbfcbdd : 0xffff958f);
        super.render(graphics, mouseX, mouseY, delta);
    }

    private void label(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.drawString(font, font.plainSubstrByWidth(text, left + panelWidth - x), x, y, color, true);
    }
}
