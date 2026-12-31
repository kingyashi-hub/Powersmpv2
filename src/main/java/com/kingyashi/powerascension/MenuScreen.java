package com.kingyashi.powerascension;

import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class MenuScreen extends Screen {
    private final String[] lines;

    MenuScreen(String text) {
        super(Component.literal("Power SMP"));
        lines = text.split("\n");
    }

    @Override
    protected void init() {
        addRenderableWidget(Button.builder(Component.literal("Close"), b -> onClose())
                .bounds(width / 2 - 50, height - 26, 100, 20).build());
    }

    @Override
    public void render(GuiGraphics g, int mouseX, int mouseY, float delta) {
        super.render(g, mouseX, mouseY, delta);
        int y = Math.max(6, (height - 30 - lines.length * 11) / 2);
        for (String line : lines) {
            g.drawCenteredString(font, line, width / 2, y, 0xFFFFFFFF);
            y += 11;
        }
    }
}
