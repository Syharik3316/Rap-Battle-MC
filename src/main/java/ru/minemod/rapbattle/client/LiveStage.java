package ru.minemod.rapbattle.client;

import java.util.List;
import java.util.Locale;
import java.util.UUID;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import ru.minemod.rapbattle.BattleNetwork;
import ru.minemod.rapbattle.BattleTimeline;
import ru.minemod.rapbattle.BossRhythm;

/** Translucent rhythm HUD. All timing and performance feedback comes from the live battle. */
final class LiveStage {
    private static final int CREAM = 0xfffff5db, MUTED = 0xffdfdce3, GREEN = 0xffa6ff82;
    private static final int ORANGE = 0xffffac55, ICE = 0xff8fe8ff, GOLD = 0xffffdd64;
    private static final int PINK = 0xffff9195, INK = 0xff201a20;
    private static final int GLASS = 0xb3121621, FROST = 0x75202e38;
    private static final int ROW_HEIGHT = 14;
    private static final int VIEWPORT_HEIGHT = 5 * ROW_HEIGHT;
    private static final int[] THERMO = {0xff69b9ff, 0xff69d9ff, 0xff79e6eb, 0xff9fefca,
            0xffcbeab1, 0xfff9e9a1, 0xffffd383, 0xffffad66, 0xffff845f, 0xffff6860};
    private UUID battleId;
    private String alias, species, translation;
    private final VerdictText verdict = new VerdictText();

    record Combo(int streak, boolean hit, float pulse) {
        static final Combo NONE = new Combo(0, false, 0);
    }

    record Practice(int tier, boolean freestyle, List<List<String>> rhymes) {}

    void render(GuiGraphics g, Minecraft mc, int w, int h, BattleNetwork.State s,
                String stage, double beat, int remainingBeats, int bpm, int cold,
                float[] levels, String track, String status, List<MobVerse> verses,
                double stageSeconds, float drum, Combo combo, boolean replay, int accents, Button punch) {
        render(g, mc, w, h, s, null, stage, beat, remainingBeats, bpm, cold, levels, track, status, verses,
            stageSeconds, drum, combo, replay, accents, punch);
    }

    void practice(GuiGraphics g, Minecraft mc, int w, int h, Practice practice, double beat, int remaining,
            int bpm, int cold, float[] levels, String track, String status, Combo combo) {
        render(g, mc, w, h, null, practice, beat < BattleTimeline.COUNT_IN ? "INTRO" : "LIVE",
            beat, remaining, bpm, cold, levels, track, status, List.of(), 0, 0, combo, false, 0, null);
    }

    private void render(GuiGraphics g, Minecraft mc, int w, int h, BattleNetwork.State s, Practice practice,
                String stage, double beat, int remainingBeats, int bpm, int cold,
                float[] levels, String track, String status, List<MobVerse> verses,
                double stageSeconds, float drum, Combo combo, boolean replay, int accents, Button punch) {
        float scale = Math.max(.05f, Math.min(1.45f, Math.min((w - 4f) / 320f, (h - 3f) / 252f)));
        int width = Math.min(540, (int) (w / scale));
        int height = (int) (h / scale);
        Font f = mc.font;
        if (s != null && !s.battleId().equals(battleId)) {
            battleId = s.battleId();
            alias = null;
            species = s.mobName();
            translation = "КУПЛЕТ СОПЕРНИКА";
        }
        if (s != null && alias == null) {
            var type = net.minecraft.resources.ResourceLocation.tryParse(s.mobType());
            String id = type == null ? "" : type.getPath();
            if (!replay && mc.level != null && mc.level.getEntity(s.mobEntityId()) instanceof LivingEntity entity) {
                species = entity.getType().getDescription().getString();
                id = BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).getPath();
            }
            alias = artist(id, s.mobName());
            translation = switch (id) {
                case "sheep" -> "ПЕРЕВОД С ОВЕЧЬЕГО";
                case "cow", "mooshroom" -> "ПЕРЕВОД С КОРОВЬЕГО";
                case "bee" -> "ПЕРЕВОД С ПЧЕЛИНОГО";
                case "creeper" -> "ПЕРЕВОД С КРИПЕРСКОГО";
                default -> "КУПЛЕТ СОПЕРНИКА";
            };
        }
        String artist = s == null ? "Тренировка" : alias;
        String boss = s == null ? "" : s.boss();
        boolean dragon = boss.equals("dragon");
        boolean freestyle = s == null ? practice.freestyle() : s.freestyle();
        var rhymes = s == null ? practice.rhymes() : s.playerRhymes();
        boolean live = stage.equals("LIVE");
        boolean mob = stage.equals("MOB");
        boolean stopped = stage.equals("STOPPED");
        boolean ended = stage.equals("WON") || stage.equals("LOST") || stopped;
        boolean won = stage.equals("WON");
        boolean intro = stage.equals("INTRO");
        boolean llm = stage.equals("LLM");
        int accent = mob ? ORANGE : ended ? (won ? GOLD : PINK) : llm ? ICE : GREEN;
        int tick = (int) Math.floor(Math.max(0, beat));
        int rounds = rhymes.size();
        int beatsPerRound = practice == null ? BattleTimeline.ROUND_BEATS : BattleTimeline.LIVE_BEATS;
        int round = Mth.clamp((tick - BattleTimeline.COUNT_IN) / beatsPerRound, 0, rounds - 1);
        int difficulty = s == null ? practice.tier() : s.tier();
        String prompt = s == null ? "" : s.prompts().get(round);
        double turnBeat = beat - (BattleTimeline.COUNT_IN + round * beatsPerRound + BattleTimeline.MOB_BEATS);
        if (live && !boss.isEmpty()) bossVignette(g, w, h, BossRhythm.pressure(boss, round + 1, turnBeat), turnBeat, dragon);
        int line = Mth.clamp((BattleTimeline.LIVE_BEATS - Math.max(1, remainingBeats)) / 4, 0, 3);
        double phase = Math.max(0, beat) - tick;
        float kick = (float) Math.max(0, 1 - phase * 4);
        int hudBottom = height - 23;
        int padY = hudBottom - 92;
        int headY = ended ? 32 : Math.max(34, Math.min(60, padY - 84));
        int usableW = width - 58;
        float offset = (w - width * scale) / 2f;

        // Reserve the vanilla boss bar and hotbar. Empty space between overlay elements remains world-rendered.
        g.pose().pushPose();
        g.pose().translate(offset, 0, 0);
        g.pose().scale(scale, scale, 1);
        int headCenter = width / 2;
        String difficultyName = difficulty == 1 ? "Лёгкий" : difficulty == 2 ? "Средний" : "Сложный";
        String info = s == null ? difficultyName + " · " + (4 * rounds) + " тактов"
            : (boss.isEmpty() ? difficultyName : dragon ? "ФИНАЛ КРАЯ" : "ТРИ ГОЛОВЫ")
                + " · " + (round + 1) + "/" + rounds + "    " + species + " · " + s.wins() + "/" + s.goal() + " побед";
        if (!boss.isEmpty() && !ended) {
            int shade = dragon ? 0xffc98aff : 0xff81e4b7;
            int rail = Math.min(150, width / 3);
            int accentStart = BattleTimeline.COUNT_IN + round * BattleTimeline.ROUND_BEATS;
            double opening = beat - accentStart;
            if (opening >= 0 && opening < 2) {
                int alpha = Math.min(190, (int) (200 * (1 - opening / 2)));
                for (int i = 0; i < 12; i++) {
                    int sx = i % 2 == 0 ? 8 + i * 6 : width - 8 - i * 6;
                    int sy = headY + (int) (i * 13 + opening * (17 + i % 5)) % (height / 2);
                    spark(g, sx, sy, 2 + i % 3, (shade & 0xffffff) | alpha << 24);
                }
                pill(g, f, prompt.toUpperCase(Locale.ROOT), headCenter, headY - 30, width - 26, shade);
            }
            for (int step = 0; step < rounds; step++) {
                int left = headCenter - rail / 2 + rail * step / rounds;
                g.fill(left, headY - 19, headCenter - rail / 2 + rail * (step + 1) / rounds - 2, headY - 17,
                    step <= round ? shade : 0xa3332f43);
            }
        }
        pill(g, f, info, headCenter, headY - 14, width - 16, MUTED);

        if (ended) {
            int aura = BattleTimeline.frostAuraDegrees(won, s.cold());
            outcomeParticles(g, width, height, stageSeconds, won, -aura);
            float reveal = (float) Math.max(0, 1 - stageSeconds * 2.6);
            centerTitle(g, f, stopped ? "БАТТЛ ПРЕРВАН" : won ? "ТВОЯ ПОБЕДА!" : "ПОБЕДА · " + artist.toUpperCase(Locale.ROOT),
                    headCenter, headY + 2, width - 14, 2.12f + reveal * .24f, accent);
            if (!s.judgeName().isBlank()) pill(g, f, "Судья · " + s.judgeName(), headCenter, headY + 29, width - 22, CREAM);
            if (s.cold() >= 0) {
                boolean icy = aura < 0;
                String result = icy ? "Морозная аура " + temperature(s.cold()) : "Подача · " + s.cold() + "/100";
                pill(g, f, result, headCenter,
                        headY + 45, width - 22, icy ? ICE : ORANGE);
                if (icy) drawThermometer(g, f, width - 29, headY + 41, 32, s.cold(), true, reveal);
            }
            if (s.wins() >= s.goal()) {
                pill(g, f, "Мастерство получено · " + species, headCenter, headY + 61, width - 22, GOLD);
            }
            int boxW = Math.min(440, width - 18);
            int x = (width - boxW) / 2;
            int top = headY + (s.wins() >= s.goal() ? 77 : 63);
            int bottom = hudBottom - 18;
            panel(g, x, top, x + boxW, bottom, accent);
            int buttonSpace = punch == null ? 0 : (int) Math.ceil(punch.getHeight() / scale) + 4;
            int buttonY = verdict.draw(g, f, s.reason(), s.quote(), s.roast(),
                x + 8, top + 7, boxW - 16, bottom - top - 12, buttonSpace);
            if (punch != null) {
                punch.setX((w - punch.getWidth()) / 2);
                punch.setY(Math.round(buttonY * scale));
            }
            String exitKey = punch != null && punch.isFocused() ? "Esc" : "Enter";
            pill(g, f, exitKey + (replay ? " · в архив" : " · вернуться в мир"), headCenter, hudBottom - 12, width, CREAM);
            g.pose().popPose();
            return;
        }

        String turn = switch (stage) {
            case "INTRO" -> "НА СЦЕНУ · " + artist.toUpperCase(Locale.ROOT);
            case "MOB" -> "ХОД: " + artist.toUpperCase(Locale.ROOT);
            case "LIVE" -> "ТВОЙ ХОД";
            case "LLM" -> "ИИ ВЫНОСИТ ВЕРДИКТ";
            case "JUDGING" -> "СУДЬЯ РЕШАЕТ";
            default -> "СВОДИМ КУПЛЕТЫ";
        };
        centerTitle(g, f, turn, headCenter, headY + 1, width - 16,
                1.78f + (llm ? drum : (intro || live || mob ? kick : 0)) * .10f, accent);
        int gridX = 9;
        int gridW = width - 62;
        if (intro) {
            centerTitle(g, f, Integer.toString(Math.max(1, remainingBeats)), headCenter, headY + 23, 60, 3.2f, GOLD);
            pill(g, f, replay ? "ПОВТОР БАТТЛА" : "На зелёном — читай в микрофон", headCenter, headY + 54, width - 32, CREAM);
        } else if (live || mob) {
            Component cue = mob ? spotlight(verses.get(round).lines().get(line), tick % 4 + phase)
                : !boss.isEmpty() ? bossInstruction(boss, round + 1, turnBeat, accents, replay)
                : Component.literal(freestyle ? "СВОБОДНЫЙ ФРИСТАЙЛ"
                    : practice == null ? "Тема · " + prompt : "Рифма · " + rhymes.get(round).get(line));
            List<FormattedCharSequence> subtitle = f.split(cue, Math.min(usableW, 355));
            int y = headY + 25;
            for (int i = 0; i < Math.min(2, subtitle.size()); i++) {
                var chunk = subtitle.get(i);
                int chunkW = f.width(chunk);
                int baseline = headCenter - chunkW / 2;
                int shake = (int) Math.round(Math.sin(phase * 45) * kick * 2);
                g.fill(baseline - 5, y - 2, baseline + chunkW + 5, y + 9, GLASS);
                g.drawString(f, chunk, baseline + shake, y, CREAM, true);
                y += 11;
            }
            if (live) {
                drawCombo(g, f, headCenter, headY + 44, combo, cold, kick);
            } else if (!boss.isEmpty()) {
                pill(g, f, dragon ? "Твой ход · выдели слог на «Кристалле»" : "Твой ход · выдели слог на «Возврате»",
                    headCenter, headY + 54, width - 18, dragon ? 0xffcc9aff : ICE);
            }
        } else if (llm) {
            drawSuspense(g, f, headCenter, headY + 71, width, stageSeconds, drum);
        } else {
            pill(g, f, stage.equals("JUDGING") ? "Сравниваем подачу и текст" : "Распознаём твою запись",
                    headCenter, headY + 27, width - 20, CREAM);
        }

        if (intro || live || mob) {
            int seconds = (int) Math.ceil(remainingBeats * 60.0 / Math.max(1, bpm));
            int labelY = padY - 12;
            String label = intro ? "ДО НАЧАЛА" : mob ? translation
                : practice != null ? "ТАКТ " + (4 * round + line + 1) + "/" + (4 * rounds)
                : "СТРОКА " + (line + 1) + "/4";
            badge(g, f, label, gridX, labelY, accent);
            String time = seconds + " с";
            badge(g, f, time, gridX + gridW - f.width(time) - 7, labelY, CREAM);
            int active = intro ? -1 : (tick - BattleTimeline.COUNT_IN) / 4;
            g.enableScissor(Math.round(offset + (gridX - 5) * scale), Math.round(padY * scale),
                Math.round(offset + (gridX + gridW + 4) * scale), Math.round((padY + VIEWPORT_HEIGHT) * scale));
            drawRows(g, f, verses, rhymes, active, tick, phase, gridX, padY, gridW, kick, combo, boss, round, accents);
            g.disableScissor();
            int gaugeX = width - 29;
            drawThermometer(g, f, gaugeX, padY + 4, 53, cold, live || mob && round > 0, kick);
            if (live && combo.pulse() > 0) thermometerImpact(g, gaugeX, padY + 6, 51, cold, combo);
        }
        int footerY = hudBottom - 7;
        badge(g, f, fit(f, track, width - 112), 9, footerY - 12, CREAM);
        if (live) {
            drawWave(g, width - 103, footerY - 9, 43, levels);
        }
        String feedback = status == null || status.isBlank() ? bpm + " BPM" : status;
        badge(g, f, fit(f, feedback, width - 110), 9, footerY, live ? GREEN : MUTED);
        String esc = replay ? "Esc · в архив" : practice != null ? "Esc · настройки" : "Esc · сдаться";
        badge(g, f, esc, width - 8 - f.width(esc) - 7, footerY, MUTED);
        g.pose().popPose();
    }

    private static Component bossInstruction(String boss, int round, double beat, int accents, boolean replay) {
        int target = BossRhythm.returnBeat(boss, round);
        boolean dragon = boss.equals("dragon");
        String text;
        int tint = dragon ? 0xffcc9aff : ICE;
        if (beat >= target + .42 && replay) {
            text = dragon ? "Кристалл · доля пройдена" : "Бит вернулся";
        } else if (beat >= target + .42) {
            boolean hit = (accents & 1 << target) != 0;
            text = hit ? (dragon ? "Кристалл разбит · +12" : "Бит пойман · +12")
                : dragon ? "Кристалл уцелел · продолжай читать" : "Возврат пропущен · продолжай читать";
            tint = hit ? GREEN : CREAM;
        } else if (beat >= target - .35) {
            text = dragon ? "СЕЙЧАС · разбей кристалл голосом!" : "СЕЙЧАС · акцент на возврате бита!";
        } else if (beat >= BossRhythm.quietStart(boss, round)) {
            int left = (int) Math.ceil(target - beat);
            text = (dragon ? "Акцент на кристалле через " : "Акцент на возврате через ") + left + " дол.";
        } else {
            text = dragon ? "Выдели слог на ячейке «Кристалл»" : "Выдели слог на ячейке «Возврат»";
        }
        return Component.literal(text).withStyle(Style.EMPTY.withColor(tint & 0xffffff));
    }

    private static void bossVignette(GuiGraphics g, int w, int h, double pressure, double beat, boolean dragon) {
        if (pressure <= 0) return;
        double cycle = beat % 2;
        double pulse = Math.max(0, 1 - cycle * 4) + .55 * Math.max(0, 1 - Math.abs(cycle - .42) * 7);
        int tint = dragon ? 0x210b31 : 0x071410;
        int rim = (int) (pressure * (145 + pulse * 69)) << 24 | tint;
        int veil = (int) (pressure * (25 + pulse * 34)) << 24 | tint;
        int edge = Math.max(6, h / 3);
        g.fill(0, 0, w, h, veil);
        g.fillGradient(0, 0, w, edge, rim, tint);
        g.fillGradient(0, h - edge, w, h, tint, rim);
    }

    static void panel(GuiGraphics g, int x, int y, int right, int bottom, int accent) {
        g.fill(x, y, right, bottom, 0xdd201922);
        g.fill(x, y, right, y + 2, accent);
    }

    private static Component spotlight(MobVerse.Line line, double beat) {
        int active = line.wordAt(beat);
        if (active < 0) return Component.literal(line.text());
        var word = line.words().get(active);
        return Component.literal(line.text().substring(0, word.start()))
            .append(Component.literal(line.text().substring(word.start(), word.end()))
                .withStyle(Style.EMPTY.withColor(GOLD & 0xffffff)))
            .append(line.text().substring(word.end()));
    }

    private static void drawRows(GuiGraphics g, Font f, List<MobVerse> verses, List<List<String>> rhymes, int active,
                                 int beat, double phase, int x, int y, int width, float kick, Combo combo,
                                 String boss, int activeRound, int accents) {
        // The last cell is deliberately wider: it holds the rhyme the ball lands on.
        int pad = width * 21 / 100;
        int[] edges = {x, x + pad, x + 2 * pad, x + 3 * pad, x + width};
        int landing = beat % 4;
        int anchor = Math.max(0, active);
        int rowsPerRound = verses.isEmpty() ? 4 : 8;
        int totalRows = rhymes.size() * rowsPerRound;
        boolean moving = active >= 0 && active + 1 < totalRows && landing == 3;
        double scroll = moving ? phase * phase * (3 - 2 * phase) : 0;
        int anchorY = y + ROW_HEIGHT - (int) Math.round(ROW_HEIGHT * scroll);
        for (int r = Math.max(0, anchor - 1); r < Math.min(totalRows, anchor + 5); r++) {
            int slot = r % rowsPerRound;
            int round = r / rowsPerRound;
            boolean mob = rowsPerRound == 8 && slot < 4;
            int playerBar = slot % 4;
            boolean current = r == active;
            boolean done = r < active;
            int accent = mob ? ORANGE : GREEN;
            int top = anchorY + (r - anchor) * ROW_HEIGHT;
            int targets = mob ? 0 : BossRhythm.targets(boss, round + 1);
            if (slot == 4) g.fill(x, top - 2, x + width - 2, top - 1, 0x8fa6ff82);
            for (int i = 0; i < 4; i++) {
                int px = edges[i];
                int right = edges[i + 1] - 2;
                boolean rhyme = i == 3;
                boolean hit = current && i == landing && phase < .38;
                int targetBit = 1 << (4 * playerBar + i);
                boolean target = (targets & targetBit) != 0;
                boolean targetHit = round == activeRound && (accents & targetBit) != 0;
                int rhymeColor = hit && !mob && rhyme ? ICE : accent;
                int fill = rhyme ? (current ? rhymeColor : done ? 0xa43e373c : mob ? 0xc6de9478 : 0xd37fca88)
                        : hit ? 0xfff1e4c9 : current ? 0xd5313443 : done ? 0x871b202b : FROST;
                if (target) fill = targetHit ? 0xff58d8ae : hit ? 0xffecd4ff
                    : boss.equals("dragon") ? 0xffb98aea : 0xff88d8bd;
                g.fill(px, top, right, top + 12, fill);
                if (current) {
                    g.fill(px, top, right, top + 1, accent);
                    g.fill(px, top + 11, right, top + 12, accent);
                }
                String word = mob ? verses.get(round).lines().get(slot).cells().get(i)
                    : rhyme ? rhymes.get(round).get(playerBar) : "";
                if (slot == 4 && i == 0 && active < r) word = "ТВОЙ ВХОД";
                int fg = hit || rhyme && !done ? INK : done ? 0xffa4a8ba : current ? CREAM : mob ? MUTED : GREEN;
                if (target) {
                    word = boss.equals("dragon") ? "КРИСТАЛЛ" : "ВОЗВРАТ";
                    fg = INK;
                }
                if (!word.isBlank()) {
                    String part = fit(f, word, right - px - 6);
                    int shake = current && i == landing ? (int) Math.round(Math.sin(phase * 51) * kick * 2) : 0;
                    g.drawString(f, part, px + (right - px - f.width(part)) / 2 + shake, top + 2, fg, !rhyme && !hit);
                } else {
                    int dot = px + (right - px) / 2;
                    g.fill(dot - 1, top + 5, dot + 1, top + 7, hit ? INK : MUTED);
                }
            }
        }
        if (active < 0) return;
        int from = (edges[landing] + edges[landing + 1]) / 2;
        int to = landing == 3 ? (moving ? x + width + pad / 2 : x + width - 5)
            : (edges[landing + 1] + edges[landing + 2]) / 2;
        int ball = combo.hit() && combo.pulse() > .2f ? ICE : GOLD;
        for (int t = 3; t >= 0; t--) {
            double p = Math.max(0, phase - t * .065);
            int cx = (int) Math.round(from + (to - from) * p);
            int cy = anchorY - 2 - (int) Math.round(8 * 4 * p * (1 - p));
            if (moving && cx >= x + width) {
                cx -= width;
                cy += ROW_HEIGHT;
            }
            if (t != 0) {
                g.fill(cx - 1, cy - 1, cx + 2, cy + 2, t < 2 ? ball : 0x99fcdfa8);
            } else {
                g.fill(cx - 4, cy - 3, cx + 4, cy + 3, INK);
                g.fill(cx - 3, cy - 4, cx + 3, cy + 4, INK);
                g.fill(cx - 3, cy - 2, cx + 3, cy + 2, ball);
                g.fill(cx - 2, cy - 3, cx + 2, cy + 3, ball);
                g.fill(cx - 2, cy - 2, cx, cy, 0xffffffff);
            }
        }
    }

    private static void drawCombo(GuiGraphics g, Font f, int x, int y, Combo combo, int cold, float kick) {
        if (combo.pulse() > 0) {
            String label = combo.hit() ? "В ДОЛЮ   ×" + combo.streak() : "СБИВ";
            int tint = combo.hit() ? ICE : ORANGE;
            int shake = combo.hit() ? 0 : Math.round((float) Math.sin(combo.pulse() * 40) * combo.pulse() * 4);
            centerTitle(g, f, label, x + shake, y, 150, 1.1f + .55f * combo.pulse(), tint);
            if (combo.hit()) {
                int distance = 53 + Math.round((1 - combo.pulse()) * 20);
                spark(g, x - distance, y + 5, 2, tint);
                spark(g, x + distance, y + 5, 2, tint);
            }
        } else if (combo.streak() >= 2) {
            pill(g, f, "КОМБО ×" + combo.streak(), x, y, 140, ICE);
        } else if (cold >= 75) {
            centerTitle(g, f, "COLD!", x, y, 100, 1.23f + .2f * kick, ICE);
        }
    }

    private static void thermometerImpact(GuiGraphics g, int x, int y, int height, int cold, Combo combo) {
        int marker = y + (100 - cold) * height / 100;
        int color = (Math.round(230 * combo.pulse()) << 24) | (combo.hit() ? 0x8fe8ff : 0xffac55);
        for (int i = 0; i < 5; i++) {
            int dx = 13 + Math.round((1 - combo.pulse()) * (4 + i));
            int dy = (i - 2) * (2 + Math.round((1 - combo.pulse()) * 5));
            spark(g, x + (i % 2 == 0 ? dx : -dx), marker + dy, 1 + i % 2, color);
        }
    }

    private static String temperature(int cold) {
        int degrees = BattleTimeline.degrees(cold);
        return (degrees > 0 ? "+" + degrees : degrees < 0 ? "−" + -degrees : "0") + "°";
    }

    private static final String[] ICE_FACE = {
        "  + + +  ", "  ++*++  ", " +*****+ ", "++*.*.*++", " ***.*** ",
        "++*...*++", " +*****+ ", "  ++*++  ", "  + + +  "
    };
    private static final String[] FLAME_FACE = {
        "     +   ", "    +*+  ", "   +**+  ", " + +***+ ", " ++****+ ",
        "+**.*.*++", "+***.***+", "++*...*+ ", " ++++++  "
    };

    private static void drawThermometer(GuiGraphics g, Font f, int x, int y, int h, int cold, boolean measured, float pulse) {
        int gaugeY = y + 2;
        g.fill(x - 10, y, x + 11, y + h + 5, 0xe1111b26);
        g.fill(x - 9, y + 1, x + 10, y + h + 4, 0xff41586e);
        g.fill(x - 8, y + 2, x + 9, y + h + 3, 0xff182432);
        g.fill(x - 6, gaugeY, x + 3, gaugeY + h + 1, 0xff0a131e);
        for (int i = 0; i < THERMO.length; i++) {
            int top = gaugeY + h * i / THERMO.length;
            int bottom = gaugeY + h * (i + 1) / THERMO.length;
            g.fill(x - 4, top, x + 2, bottom, THERMO[i]);
            g.fill(x - 4, top, x - 3, bottom, 0x6affffff);
            g.fill(x + 1, top, x + 2, bottom, 0x58000f20);
            g.fill(x + 4, top, x + (i % 3 == 0 ? 8 : 6), top + 1, MUTED);
        }
        face(g, ICE_FACE, x - 4, y - 12, 0xff45a5ed, 0xffb5f2ff);
        face(g, FLAME_FACE, x - 4, y + h + 6, 0xfff95c42, 0xffffce64);
        scaledLabel(g, f, "COLD", x + 16, y - 10, ICE);
        scaledLabel(g, f, "HOT", x + 16, y + h + 7, ORANGE);
        if (measured) {
            int marker = gaugeY + (100 - Mth.clamp(cold, 0, 100)) * (h - 1) / 100;
            g.fill(x - 8, marker - 2, x + 9, marker + 3, INK);
            g.fill(x - 8, marker - 1, x + 8, marker + 1, CREAM);
            g.fill(x - 10, marker - 2, x - 7, marker + 2, cold >= 50 ? ICE : ORANGE);
            if (pulse > .4f) g.fill(x - 11, marker - 1, x - 10, marker + 1, CREAM);
            pill(g, f, temperature(cold), x, y + h + 18, 43, cold >= 50 ? ICE : ORANGE);
        }
    }

    private static void face(GuiGraphics g, String[] sprite, int x, int y, int edge, int center) {
        for (int dy = 0; dy < sprite.length; dy++) {
            for (int dx = 0; dx < sprite[dy].length(); dx++) {
                char pixel = sprite[dy].charAt(dx);
                if (pixel == ' ') continue;
                int color = pixel == '+' ? edge : pixel == '*' ? center : INK;
                g.fill(x + dx, y + dy, x + dx + 1, y + dy + 1, color);
            }
        }
    }

    private static void drawSuspense(GuiGraphics g, Font f, int x, int y, int width, double seconds, float drum) {
        int radius = Math.min(87, width / 4);
        g.fill(x - radius - 7, y - 28, x + radius + 7, y + 25, 0xd0111724);
        g.fill(x - radius - 7, y - 28, x + radius + 7, y - 27, 0xff5e7d9a);
        g.fill(x - radius - 7, y + 24, x + radius + 7, y + 25, 0xff5e7d9a);
        for (int i = -10; i <= 10; i++) {
            int px = x + i * (radius / 11);
            double wave = Math.sin(i * .75 - seconds * 7) * Math.cos(i * .13);
            int bar = 2 + (int) (Math.abs(wave) * (8 + 11 * drum));
            int color = Math.abs(i) < 3 ? CREAM : i % 2 == 0 ? ICE : 0xff8081dc;
            g.fill(px - 1, y - bar, px + 2, y + bar + 1, color);
        }
        int ripple = 8 + Math.round((1 - drum) * (radius - 12));
        if (drum > .15f) {
            g.fill(x - ripple, y - 21, x - ripple + 2, y + 21, ICE);
            g.fill(x + ripple - 1, y - 21, x + ripple + 1, y + 21, ICE);
        }
        pill(g, f, "Рифмы · панчи · подача", x, y + 36, width - 18, MUTED);
    }

    private static void outcomeParticles(GuiGraphics g, int w, int h, double seconds, boolean won, int frost) {
        if (frost >= 15) {
            int count = 8 + frost / 2;
            for (int i = 0; i < count; i++) {
                int x = i % 2 == 0 ? 4 + i * 19 % (w / 6) : w - 5 - i * 13 % (w / 6);
                int y = Math.floorMod((int) (i * 43 + seconds * (11 + i % 9)), h);
                if (i % 4 == 0) spark(g, x, y, 2, 0x9ca5e5ff);
                else g.fill(x, y, x + 1, y + 2, 0xbadaefff);
            }
        }
        if (seconds >= 1.45) return;
        int count = won ? 28 : 15;
        for (int i = 0; i < count; i++) {
            double angle = i * 2.39996;
            double travel = (12 + i % 7 * 10) * Math.min(seconds * 2.8, 1.45);
            int x = (int) (w / 2f + Math.cos(angle) * travel * 1.6);
            int y = (int) (h / 4f + Math.sin(angle) * travel + seconds * seconds * (won ? 21 : 43));
            int opacity = (int) (210 * (1 - seconds / 1.45));
            int rgb = won ? i % 2 == 0 ? 0xffdd64 : 0x8fe8ff : i % 2 == 0 ? 0xff7373 : 0x76717c;
            if (opacity > 8) spark(g, x, y, i % 3 + 1, (opacity << 24) | rgb);
        }
    }

    private static void spark(GuiGraphics g, int x, int y, int radius, int color) {
        g.fill(x - radius, y, x + radius + 1, y + 1, color);
        g.fill(x, y - radius, x + 1, y + radius + 1, color);
    }

    private static void drawWave(GuiGraphics g, int x, int y, int w, float[] levels) {
        g.fill(x - 3, y - 6, x + w + 3, y + 6, GLASS);
        g.fill(x, y, x + w, y + 1, MUTED);
        if (levels == null) return;
        for (int i = 0; i < levels.length; i++) {
            int a = Math.round(5 * (float) Math.sqrt(Mth.clamp(levels[i], 0, 1)));
            int px = x + i * w / levels.length;
            if (a > 0) g.fill(px, y - a, px + 1, y + a + 1, ICE);
        }
    }

    private static String artist(String id, String display) {
        return switch (id) {
            case "cow", "mooshroom" -> "Биг Говядина";
            case "creeper" -> "МС Бабах";
            case "sheep" -> "МС Шерсть";
            case "bee" -> "МС Пчелоджаз";
            case "pig" -> "Лил Пятачок";
            case "chicken" -> "Коко Бит";
            case "goat" -> "Рогатый Хайп";
            case "wolf" -> "Диджей Вой";
            case "cat", "ocelot" -> "Кот на Басу";
            case "villager", "wandering_trader" -> "Эмси Изумруд";
            case "zombie", "husk", "drowned" -> "Лил Мертвяк";
            case "skeleton", "stray" -> "Костя Флоу";
            case "spider", "cave_spider" -> "Восемь Ног";
            case "enderman" -> "Лил Блинк";
            case "slime", "magma_cube" -> "Бас в Кубе";
            case "iron_golem" -> "Железный Куплет";
            case "warden" -> "Слепой Саб";
            case "wither" -> "Три Микрофона";
            case "ender_dragon" -> "Королева Края";
            default -> "МС " + display;
        };
    }

    private static String fit(Font f, String str, int width) {
        return f.width(str) <= width ? str : f.plainSubstrByWidth(str, Math.max(0, width - f.width("…"))) + "…";
    }

    private static void badge(GuiGraphics g, Font f, String str, int x, int y, int color) {
        g.fill(x, y - 2, x + f.width(str) + 7, y + 10, GLASS);
        g.drawString(f, str, x + 3, y, color, true);
    }

    private static void scaledLabel(GuiGraphics g, Font f, String str, int x, int y, int color) {
        float scale = Math.min(1f, 22f / (f.width(str) + 7));
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        badge(g, f, str, -(f.width(str) + 7) / 2, 0, color);
        g.pose().popPose();
    }

    private static void pill(GuiGraphics g, Font f, String str, int cx, int y, int maxWidth, int color) {
        String shown = fit(f, str, maxWidth - 8);
        badge(g, f, shown, cx - (f.width(shown) + 7) / 2, y, color);
    }

    static void centerTitle(GuiGraphics g, Font f, String value, int cx, int y, int maxWidth,
                                    float desired, int color) {
        var component = Component.literal(value).withStyle(ChatFormatting.BOLD);
        int width = f.width(component);
        float scale = Math.min(desired, maxWidth / (float) Math.max(1, width));
        g.pose().pushPose();
        g.pose().translate(cx - width * scale / 2, y, 0);
        g.pose().scale(scale, scale, 1);
        g.drawString(f, component, -1, 1, INK, false);
        g.drawString(f, component, 1, 1, INK, false);
        g.drawString(f, component, 0, -1, INK, false);
        g.drawString(f, component, 0, 0, color, true);
        g.pose().popPose();
    }
}
