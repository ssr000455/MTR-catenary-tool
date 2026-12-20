package org.mtr.catenarytool.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.mtr.catenarytool.theme.MtrTechTheme;

/**
 * 危险操作二次确认屏。
 */
public final class ConfirmActionScreen extends Screen {

    private static final int MARGIN = 20;

    private final Screen parent;
    private final Text message;
    private final Runnable onConfirm;

    public ConfirmActionScreen(Screen parent, Text title, Text message, Runnable onConfirm) {
        super(title);
        this.parent = parent;
        this.message = message;
        this.onConfirm = onConfirm;
    }

    @Override
    protected void init() {
        int buttonW = Math.max(70, Math.min(110, (width - MARGIN * 2 - 8) / 2));
        int centerX = width / 2;
        int y = height - 34;
        addDrawableChild(ButtonWidget.builder(Text.translatable("ui.mtr_catenary_tool.confirm"), b -> confirm())
                .dimensions(centerX - buttonW - 3, y, buttonW, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("ui.mtr_catenary_tool.cancel"), b -> close())
                .dimensions(centerX + 3, y, buttonW, 20).build());
    }

    private void confirm() {
        onConfirm.run();
        if (client != null) {
            client.setScreen(parent);
        }
    }

    @Override
    public void renderBackground(DrawContext context) {
        context.fill(0, 0, width, height, MtrTechTheme.BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(textRenderer, title, MARGIN, 18, MtrTechTheme.TEXT_PRIMARY);
        String text = message == null ? "" : message.getString();
        int lineY = 42;
        for (String line : text.split("\n")) {
            context.drawTextWithShadow(textRenderer,
                    textRenderer.trimToWidth(line, width - MARGIN * 2), MARGIN, lineY, MtrTechTheme.TEXT_SECONDARY);
            lineY += 12;
        }
    }

    @Override
    public void close() {
        if (client != null) {
            client.setScreen(parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
