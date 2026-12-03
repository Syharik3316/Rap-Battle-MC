package ru.minemod.rapbattle.client;

import java.util.List;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.FormattedCharSequence;

/** One readable verdict, including legacy recordings with longer commentary. */
final class VerdictText {
    private record Content(String reason, String quote, String roast, int width, int height, Font font) {}
    private Content cached;
    private List<FormattedCharSequence> lines = List.of();
    private float scale;

    void draw(GuiGraphics g, Font font, String reason, String quote, String roast,
              int x, int y, int width, int height) {
        if (width <= 0 || height <= 0) return;
        var content = new Content(reason, quote, roast, width, height, font);
        if (!content.equals(cached)) {
            var text = Component.literal(reason);
            if (!quote.isBlank()) text.append(Component.literal("\n\n«" + quote + "»")
                .withStyle(Style.EMPTY.withColor(0xa6ff82).withItalic(true)));
            if (!roast.isBlank()) text.append("\n" + roast);
            scale = 1f;
            while (true) {
                lines = font.split(text, (int) (width / scale));
                int needed = lines.size() * (font.lineHeight + 1);
                if (needed * scale <= height) break;
                scale *= .95f;
            }
            cached = content;
        }
        g.pose().pushPose();
        g.pose().translate(x, y, 0);
        g.pose().scale(scale, scale, 1);
        for (int i = 0; i < lines.size(); i++)
            g.drawString(font, lines.get(i), 0, i * (font.lineHeight + 1), 0xfffff5db, false);
        g.pose().popPose();
    }
}
