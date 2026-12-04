package ru.minemod.rapbattle.client;

import java.io.IOException;
import java.util.EnumMap;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.CycleButton;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.ConfirmScreen;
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
import ru.minemod.rapbattle.BattleNetwork;
import ru.minemod.rapbattle.JudgeProfile.Criticism;
import ru.minemod.rapbattle.JudgeProfile.Connection;
import ru.minemod.rapbattle.JudgeProfile.Mode;
import ru.minemod.rapbattle.RapBattle;
import ru.minemod.rapbattle.RapSettings;

@Mod.EventBusSubscriber(modid = RapBattle.ID, value = Dist.CLIENT)
public final class JudgeSettingsScreen extends Screen {
    private record Draft(String endpoint, String model, String keyEnv, String key) {}

    private final Screen parent;
    private final boolean serverAdmin;
    private final EnumMap<Connection, Draft> drafts = new EnumMap<>(Connection.class);
    private Mode mode;
    private Criticism criticism;
    private CycleButton<Criticism> criticismButton;
    private Connection connection;
    private CycleButton<Connection> service;
    private EditBox endpoint;
    private EditBox model;
    private EditBox keyEnv;
    private EditBox key;
    private EditBox whisper;
    private String error = "";
    private int left;
    private int top;
    private int panelWidth;

    public static void register() {
        ModLoadingContext.get().registerExtensionPoint(ConfigScreenHandler.ConfigScreenFactory.class,
            () -> new ConfigScreenHandler.ConfigScreenFactory(parent -> new JudgeSettingsScreen(parent)));
    }

    @SubscribeEvent
    public static void addOptionsButton(ScreenEvent.Init.Post event) {
        if (!(event.getScreen() instanceof OptionsScreen options)) return;
        event.addListener(Button.builder(Component.literal("Rap Battle"),
            button -> Minecraft.getInstance().setScreen(new JudgeSettingsScreen(options)))
            .bounds(options.width - 98, 6, 92, 18).build());
    }

    private JudgeSettingsScreen(Screen parent) {
        this(parent,null);
    }

    JudgeSettingsScreen(Screen parent, JudgeProfile serverProfile) {
        super(Component.literal(serverProfile == null ? "Rap Battle · Судья" : "Rap Battle · Судья сервера"));
        serverAdmin = serverProfile != null;
        this.parent = parent;
        JudgeProfile settings = serverAdmin ? serverProfile : RapSettings.judgeProfile();
        mode = settings.mode();
        criticism = settings.criticism();
        connection = settings.connection();
        drafts.put(connection, new Draft(settings.endpoint(), settings.model(), settings.keyEnv(),
            serverAdmin ? "" : RapSettings.savedJudgeKey(settings)));
    }

    @Override protected void init() {
        if (endpoint != null) drafts.put(connection, readDraft());
        String whisperDraft = whisper == null ? RapSettings.whisperModel() : whisper.getValue();
        panelWidth = Math.min(384, width - 18);
        left = (width - panelWidth) / 2;
        top = Math.max(2, (height - 239) / 2);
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
                    refreshControls();
                    error = "";
                }));
        criticismButton = addRenderableWidget(CycleButton.<Criticism>builder(value -> Component.literal(value.label()))
            .withValues(Criticism.values()).withInitialValue(criticism)
            .withTooltip(value -> Tooltip.create(Component.literal(value.hint())))
            .create(left, top + 43, first, 20, Component.literal("Критика"), (button, value) -> criticism = value));
        endpoint = field(left, top + 73, panelWidth, "URL обработчика", 512);
        model = field(left, top + 101, half, "Имя модели судьи", 128);
        keyEnv = field(left + half + 8, top + 101, panelWidth - half - 8, "Переменная окружения", 128);
        key = field(left, top + 129, panelWidth, "Сохранённый API-ключ", 512);
        if (!serverAdmin) {
            whisper = field(left, top + 157, panelWidth, "Модель Whisper через API", 128);
            whisper.setHint(Component.literal("whisper-large-v3-turbo"));
            whisper.setValue(whisperDraft);
        }
        key.setFormatter((text, start) -> FormattedCharSequence.forward("•".repeat(text.length()), Style.EMPTY));
        // An autofilled credential belongs to the saved endpoint, even during an unsaved API test.
        endpoint.setResponder(value -> {
            error = "";
            var old = RapSettings.judgeProfile();
            if (connection == old.connection() && !value.strip().equals(old.endpoint())
                    && key.getValue().equals(RapSettings.savedJudgeKey(old))) key.setValue("");
        });
        setDraft();
        refreshControls();

        int third = (panelWidth - 8) / 3, actions = statusY() + 13;
        addRenderableWidget(Button.builder(Component.literal("Сохранить"), button -> save())
            .bounds(left, actions, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal(serverAdmin ? "Тест судьи" : "Тест API"), button -> test())
            .bounds(left + third + 4, actions, third, 20).build());
        addRenderableWidget(Button.builder(Component.literal("Назад"), button -> onClose())
            .bounds(left + 2 * (third + 4), actions, third, 20).build());
        var commands = minecraft.getConnection() == null ? null : minecraft.getConnection().getCommands().getRoot().getChild("rapbattle");
        boolean canAdmin = !serverAdmin && commands != null && commands.getChild("judge") != null;
        int columns = serverAdmin ? 2 : canAdmin ? 4 : 3;
        int itemWidth = (panelWidth - (columns - 1) * 4) / columns, gap = itemWidth + 4;
        addRenderableWidget(Button.builder(Component.literal(canAdmin ? "Музыка" : "Музыка и записи"), button ->
            minecraft.setScreen(new BattleOptionsScreen(this))).bounds(left, actions + 23, itemWidth, 20).build());
        if (!serverAdmin) addRenderableWidget(Button.builder(Component.literal("Микрофон"), button ->
            minecraft.setScreen(new MicrophoneScreen(this, whisperAccess(readDraft()))))
            .bounds(left + gap, actions + 23, itemWidth, 20).build());
        if (canAdmin) addRenderableWidget(Button.builder(Component.literal("Сервер"), button ->
            minecraft.getConnection().sendCommand("rapbattle judge")).bounds(left + 2 * gap, actions + 23, itemWidth, 20).build())
            .setTooltip(Tooltip.create(Component.literal("Судья сервера")));
        int resetX = left + (columns - 1) * gap;
        var reset = addRenderableWidget(Button.builder(Component.literal("Сброс побед…"), button ->
            minecraft.setScreen(new ConfirmScreen(confirmed -> {
                if (confirmed && minecraft.player != null) BattleNetwork.resetMastery();
                minecraft.setScreen(this);
            }, Component.literal("Сбросить победы над всеми мобами?"),
                Component.literal("Твои счётчики в этом мире вернутся к 0. С мобами снова придётся баттлиться. Достижения и записи сохранятся."),
                Component.literal("Сбросить победы"), Component.literal("Отмена"))))
            .bounds(resetX, actions + 23, left + panelWidth - resetX, 20).build());
        reset.active = minecraft.player != null && minecraft.getConnection() != null
            && BattleNetwork.present(minecraft.getConnection().getConnection());
        if (!reset.active) reset.setTooltip(Tooltip.create(Component.literal("Открой настройки внутри мира.")));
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
        boolean usesVoiceApi = whisper != null && connection == Connection.OPENAI;
        service.active = usesLlm || !serverAdmin;
        criticismButton.active = usesLlm;
        for (EditBox field : new EditBox[] {endpoint, model, keyEnv, key}) {
            boolean editable = usesLlm || (usesVoiceApi && field != model);
            field.active = editable;
            field.setEditable(editable);
        }
        if (whisper != null) {
            whisper.active = usesVoiceApi;
            whisper.setEditable(usesVoiceApi);
        }
    }

    private void save() {
        Draft draft = readDraft();
        try {
            var profile = profile(draft);
            if (serverAdmin) {
                ru.minemod.rapbattle.OnlineNetwork.toServer(new ru.minemod.rapbattle.OnlineNetwork.AdminEdit(profile, draft.key().strip(), false));
                return;
            }
            RapSettings.saveJudge(profile, draft.key().strip(), connection == Connection.OPENAI ? whisper.getValue().strip() : "");
            onClose();
        } catch (IllegalArgumentException invalid) {
            error = invalid.getMessage();
        } catch (IOException failure) {
            error = "Не удалось записать настройки Rap Battle.";
        }
    }

    private JudgeProfile profile(Draft draft) {
        return new JudgeProfile(mode, connection, draft.endpoint().strip(), draft.model().strip(), draft.keyEnv().strip(), criticism);
    }

    private void test() {
        if (!serverAdmin) {
            Draft draft = readDraft();
            minecraft.setScreen(new ApiDiagnosticsScreen(this, profile(draft), draft.key().strip(), whisperAccess(draft)));
            return;
        }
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
        error = "Сервер ждёт вердикт по тестовому куплету…";
        ru.minemod.rapbattle.OnlineNetwork.toServer(new ru.minemod.rapbattle.OnlineNetwork.AdminEdit(profile, draft.key().strip(), true));
    }

    private Supplier<RapSettings.VoiceApi> whisperAccess(Draft draft) {
        String name = whisper.getValue().strip();
        JudgeProfile profile = profile(draft);
        if (name.isBlank() || profile.connection() != Connection.OPENAI)
            return () -> RapSettings.get("voice.mode", "").equals("api") ? RapSettings.voiceApi() : null;
        return () -> RapSettings.sharedVoiceApi(profile, draft.key().strip(), name);
    }

    @Override public void onClose() {
        minecraft.setScreen(parent);
    }

    void serverNotice(String message) { error = message; }

    private int statusY() { return top + (serverAdmin ? 151 : 179); }

    @Override public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        renderBackground(graphics);
        graphics.drawCenteredString(font, title, width / 2, top + 3, 0xffffe39a);
        String details = mode == Mode.RULES ? "Ритм и рифмы · без запросов к LLM"
            : "Лимит на 1 раунд · " + profile(readDraft()).verdictTimeout(1) + " с";
        label(graphics, details, service.getX(), top + 49, 0xff9fddf6);
        label(graphics, "URL обработчика", left, top + 64, 0xffe6edf7);
        label(graphics, "Имя модели судьи", left, top + 92, 0xffe6edf7);
        label(graphics, "Переменная окружения", keyEnv.getX(), top + 92, 0xffe6edf7);
        label(graphics, serverAdmin ? "Новый ключ · пусто для сохранения прежнего" : "API-ключ · сохраняется на этом компьютере", left, top + 120, 0xffe6edf7);
        if (!serverAdmin) label(graphics, connection == Connection.OPENAI ? "Модель Whisper · пусто для отключения"
            : "Модель Whisper · нужен OpenAI-совместимый API", left, top + 148, 0xffe6edf7);
        boolean remote = minecraft.getConnection() != null && !minecraft.hasSingleplayerServer();
        String hint = serverAdmin ? "Общие настройки для всех дуэлей сервера." : remote ? "Серверный судья: /rapbattle judge (оператор)."
            : "Настройки применятся в следующем баттле.";
        label(graphics, error.isEmpty() ? hint : error, left, statusY(),
            error.startsWith("Вердикт получен") ? 0xffa6ff82 : error.isEmpty() ? 0xffbfcbdd : 0xffff958f);
        super.render(graphics, mouseX, mouseY, delta);
    }

    private void label(GuiGraphics graphics, String text, int x, int y, int color) {
        graphics.drawString(font, font.plainSubstrByWidth(text, left + panelWidth - x), x, y, color, true);
    }
}
