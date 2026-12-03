package ru.minemod.rapbattle.client;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

final class StageButton extends Button {
    private final int tint;

    StageButton(int x, int y, int width, int height, String text, int tint, OnPress press) {
        super(x, y, width, height, Component.literal(text), press, DEFAULT_NARRATION);
        this.tint = tint;
    }

    @Override protected void renderWidget(GuiGraphics g, int mouseX, int mouseY, float delta) {
        int x = getX(), y = getY();
        boolean focus = active && isHoveredOrFocused();
        g.fill(x, y, x + width, y + height, focus ? 0xf0344351 : 0xe918202c);
        g.fill(x, y, x + 2, y + height, active ? tint : 0xff56606e);
        if (focus) g.fill(x + 2, y + height - 1, x + width, y + height, tint);
        var font = Minecraft.getInstance().font;
        String text = font.plainSubstrByWidth(getMessage().getString(), width - 10);
        g.drawCenteredString(font, text, x + width / 2 + 1, y + (height - 8) / 2, active ? 0xfffff5db : 0xffa4acbd);
    }
}
