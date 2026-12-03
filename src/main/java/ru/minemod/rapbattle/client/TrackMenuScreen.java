package ru.minemod.rapbattle.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;
import ru.minemod.rapbattle.BattleTimeline;
import ru.minemod.rapbattle.BattleTimeline.Recording;

/** The catalogue stays inside its host screen so browsing never leaves an online lobby. */
abstract class TrackMenuScreen extends Screen {
    protected static final List<String> TIERS = List.of("Лёгкая", "Средняя", "Сложная");
    private int tier, page, rows;
    private String selected = "", query = "", sampleId = "";
    private List<Recording> matches = List.of();
    private final List<Button> titles = new ArrayList<>(), samples = new ArrayList<>();
    private Button previous, next;
    private EditBox search;
    private BattleRecord sample;
    private long sampleEnds;

    TrackMenuScreen(Component title) { super(title); }

    protected abstract void initPanel();
    protected abstract void renderPanel(GuiGraphics g, int mx, int my, float delta);
    protected abstract void selectTrack(int tier, String id);

    static String trackLabel(String id) {
        return BattleTimeline.CATALOG.stream().filter(t -> t.id().equals(id))
            .map(Recording::label).findFirst().orElse("Автовыбор");
    }

    static List<Recording> searchTracks(int tier, String query) {
        String[] terms = query.strip().toLowerCase(Locale.ROOT).split("\\s+");
        return BattleTimeline.CATALOG.stream().filter(t -> t.tier() == tier)
            .filter(t -> {
                String label = t.label().toLowerCase(Locale.ROOT);
                return Arrays.stream(terms).allMatch(label::contains);
            }).sorted(Comparator.comparing(Recording::title, String.CASE_INSENSITIVE_ORDER)
                .thenComparing(Recording::artist, String.CASE_INSENSITIVE_ORDER)).toList();
    }

    protected final boolean browsing() { return tier != 0; }
    protected final void updateSelectedTrack(String id) { selected = id; }

    protected final void openCatalogue(int difficulty, String id) {
        stopSample();
        tier = difficulty;
        selected = id;
        query = "";
        page = 0;
        var tracks = searchTracks(tier, query);
        for (int i = 0; i < tracks.size(); i++) {
            if (tracks.get(i).id().equals(selected)) page = i / rowCount();
        }
        rebuildWidgets();
    }

    protected final void dismissCatalogue() {
        stopSample();
        tier = 0;
        search = null;
    }

    protected final boolean backFromCatalogue() {
        if (!browsing()) return false;
        dismissCatalogue();
        rebuildWidgets();
        return true;
    }

    private void choose(String id) {
        int difficulty = tier;
        dismissCatalogue();
        if (!selected.equals(id)) selectTrack(difficulty, id);
        rebuildWidgets();
    }

    private int rowCount() { return Math.max(1, Math.min(14, (height - 93) / 21)); }

    @Override protected final void init() {
        if (!browsing()) {
            initPanel();
            return;
        }
        rows = rowCount();
        int w = Math.min(460, width - 18), x = (width - w) / 2;
        search = addRenderableWidget(new EditBox(font, x, 26, w - 98, 18, Component.literal("Поиск по трекам")));
        search.setHint(Component.literal("Название, артист или BPM"));
        search.setMaxLength(80);
        search.setValue(query);
        setInitialFocus(search);
        button(x + w - 94, 25, 94, "Автовыбор", () -> choose(""));
        titles.clear();
        samples.clear();
        for (int i = 0; i < rows; i++) {
            int row = i, y = 51 + i * 21;
            titles.add(button(x, y, w - 66, "", () -> choose(at(row).id())));
            samples.add(button(x + w - 62, y, 62, "", () -> {
                var t = at(row);
                playSample(t.id(), t.bpm());
                refreshRows();
            }));
        }
        previous = button(x, height - 27, 38, "‹", () -> turnPage(-1));
        next = button(x + 42, height - 27, 38, "›", () -> turnPage(1));
        previous.setTooltip(Tooltip.create(Component.literal("Предыдущая страница")));
        next.setTooltip(Tooltip.create(Component.literal("Следующая страница")));
        button(x + w - 62, height - 27, 62, "Назад", this::backFromCatalogue);
        matches = searchTracks(tier, query);
        refreshRows();
        search.setResponder(value -> {
            query = value;
            page = 0;
            matches = searchTracks(tier, query);
            refreshRows();
        });
    }

    private Button button(int x, int y, int w, String text, Runnable action) {
        return addRenderableWidget(Button.builder(Component.literal(text), b -> action.run())
            .bounds(x, y, w, 19).build());
    }

    private Recording at(int row) { return matches.get(page * rows + row); }
    private int lastPage() { return Math.max(0, (matches.size() - 1) / rows); }
    private void turnPage(int change) {
        page = Math.max(0, Math.min(lastPage(), page + change));
        refreshRows();
    }

    private void refreshRows() {
        page = Math.min(page, lastPage());
        previous.active = page > 0;
        next.active = page < lastPage();
        for (int row = 0; row < rows; row++) {
            Button pick = titles.get(row), listen = samples.get(row);
            pick.visible = listen.visible = page * rows + row < matches.size();
            if (!pick.visible) continue;
            var t = at(row);
            String label = (selected.equals(t.id()) ? "✓ " : "") + t.title() + " · " + t.artist();
            String bpm = " · " + t.bpm() + " BPM";
            pick.setMessage(Component.literal(font.plainSubstrByWidth(label, pick.getWidth() - 12 - font.width(bpm)) + bpm));
            pick.setTooltip(Tooltip.create(Component.literal(t.label())));
            listen.setMessage(Component.literal(t.id().equals(sampleId) ? "Стоп" : "Слушать"));
        }
    }

    protected final void playSample(String id, int bpm) {
        boolean playing = sampleId.equals(id) && sample != null;
        stopSample();
        if (playing) return;
        sampleId = id;
        sample = new BattleRecord(id, bpm);
        sample.start();
        sampleEnds = System.nanoTime() + 14_000_000_000L;
    }

    protected final void stopSample() {
        if (sample != null) sample.stop();
        sample = null;
        sampleId = "";
    }

    @Override public void tick() {
        if (sample != null && System.nanoTime() >= sampleEnds) {
            stopSample();
            if (browsing()) refreshRows();
        }
        if (browsing()) search.tick();
    }

    @Override public void removed() { stopSample(); }

    @Override public boolean mouseClicked(double x, double y, int button) {
        boolean wasBrowsing = browsing();
        boolean handled = super.mouseClicked(x, y, button);
        // A button can rebuild the screen inside onPress, before Minecraft focuses the clicked widget.
        if (!wasBrowsing && browsing()) setInitialFocus(search);
        return handled;
    }

    @Override public boolean mouseScrolled(double x, double y, double amount) {
        if (!browsing() || amount == 0) return super.mouseScrolled(x, y, amount);
        turnPage(amount > 0 ? -1 : 1);
        return true;
    }

    @Override public boolean keyPressed(int key, int scan, int mods) {
        if (browsing() && (key == GLFW.GLFW_KEY_PAGE_UP || key == GLFW.GLFW_KEY_PAGE_DOWN)) {
            turnPage(key == GLFW.GLFW_KEY_PAGE_UP ? -1 : 1);
            return true;
        }
        return super.keyPressed(key, scan, mods);
    }

    @Override public final void render(GuiGraphics g, int mx, int my, float delta) {
        if (browsing()) {
            renderBackground(g);
            g.drawCenteredString(font, "Каталог битов · " + TIERS.get(tier - 1), width / 2, 9, 0xffffe39a);
            if (matches.isEmpty()) g.drawCenteredString(font, "Ничего не найдено", width / 2, 60, 0xffc7bed8);
            int x = (width - Math.min(460, width - 18)) / 2;
            String count = matches.isEmpty() ? "0 треков" : (page + 1) + " / " + (lastPage() + 1) + "   ·   Треков: " + matches.size();
            g.drawString(font, count, x + 87, height - 21, 0xffa5ddf6);
        } else renderPanel(g, mx, my, delta);
        super.render(g, mx, my, delta);
    }
}
