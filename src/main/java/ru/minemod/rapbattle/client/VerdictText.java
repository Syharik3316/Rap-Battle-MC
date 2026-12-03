package ru.minemod.rapbattle.client;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/** One readable verdict, including legacy recordings with longer commentary. */
final class VerdictText {
    private record Content(String reason, String quote, String roast, int width, int height, int buttonSpace, Font font) {}
    private Content cached;
    private List<FormattedCharSequence> lines = List.of();
    private List<FormattedCharSequence> afterButton = List.of();
    private float scale;

    void draw(GuiGraphics g, Font font, String reason, String quote, String roast,
              int x, int y, int width, int height) {
        draw(g, font, reason, quote, roast, x, y, width, height, 0);
    }

    int draw(GuiGraphics g, Font font, String reason, String quote, String roast,
              int x, int y, int width, int height, int buttonSpace) {
        if (width <= 0 || height <= buttonSpace) return y;
        var content = new Content(reason, quote, roast, width, height, buttonSpace, font);
        int step = font.lineHeight + 1;
        if (!content.equals(cached)) {
            var text = Component.literal(reason);
            if (!quote.isBlank()) text.append(Component.literal("\n\n«" + quote + "»")
                .withStyle(Style.EMPTY.withColor(0xa6ff82).withItalic(true)));
            if (buttonSpace == 0 && !roast.isBlank()) text.append("\n" + roast);
            scale = 1f;
            while (true) {
                lines = font.split(text, (int) (width / scale));
                afterButton = buttonSpace > 0 && !roast.isBlank()
                    ? font.split(Component.literal(roast), (int) (width / scale)) : List.of();
                int needed = (lines.size() + afterButton.size()) * step;
                if (needed * scale + buttonSpace <= height) break;
                scale *= .95f;
            }
            cached = content;
        }
        drawLines(g, font, lines, step, x, y);
        int buttonY = y + (int) Math.ceil(lines.size() * step * scale);
        drawLines(g, font, afterButton, step, x, buttonY + buttonSpace - 1);
        return buttonY + 1;
    }

    private void drawLines(GuiGraphics g, Font font, List<FormattedCharSequence> text, int step, int x, int y) {
        if (text.isEmpty()) return;
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        for (int i = 0; i < text.size(); i++)
            g.drawString(font, text.get(i), 0, i * step, 0xfffff5db, false);
        g.pose().popPose();
    }
}
