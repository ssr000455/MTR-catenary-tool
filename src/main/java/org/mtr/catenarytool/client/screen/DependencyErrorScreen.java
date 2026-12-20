package org.mtr.catenarytool.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.screen.TitleScreen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.mtr.catenarytool.client.ClientHooks;
import org.mtr.catenarytool.compat.ModCompatibility;
import org.mtr.catenarytool.theme.MtrTechTheme;

/**
 * 启动依赖校验失败时的安全退出界面：列出缺失项并允许退出游戏或返回主菜单。
 */
public final class DependencyErrorScreen extends Screen {

    private final Screen parent;
    private final ModCompatibility.Report report;

    public DependencyErrorScreen(Screen parent, ModCompatibility.Report report) {
        super(Text.translatable("screen.mtr_catenary_tool.dependency_error"));
        this.parent = parent;
        this.report = report;
    }

    @Override
    protected void init() {
        int centerX = width / 2;
        int bottom = height - 54;
        addDrawableChild(ButtonWidget.builder(Text.translatable("screen.mtr_catenary_tool.dependency_exit"),
                b -> {
                    if (client != null) {
                        client.scheduleStop();
                    }
                }).dimensions(centerX - 154, bottom, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("screen.mtr_catenary_tool.dependency_recheck"),
                b -> {
                    ClientHooks.refreshCompatibility();
                    ModCompatibility.Report latest = ClientHooks.compatibility();
                    if (client != null) {
                        client.setScreen(latest.ok() ? new TitleScreen() : new DependencyErrorScreen(parent, latest));
                    }
                }).dimensions(centerX - 50, bottom, 100, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("gui.back"), b -> {
            if (client != null) {
                client.setScreen(parent == null ? new TitleScreen() : parent);
            }
        }).dimensions(centerX + 54, bottom, 100, 20).build());
    }

    @Override
    public void renderBackground(DrawContext context) {
        context.fill(0, 0, width, height, MtrTechTheme.BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int centerX = width / 2;
        int y = Math.max(40, height / 2 - 64);
        context.drawCenteredTextWithShadow(textRenderer, title, centerX, y, MtrTechTheme.ERROR);
        y += 20;
        context.drawCenteredTextWithShadow(textRenderer,
                Text.translatable("screen.mtr_catenary_tool.dependency_hint"), centerX, y, MtrTechTheme.TEXT_PRIMARY);
        y += 18;
        context.drawCenteredTextWithShadow(textRenderer,
                Text.translatable("screen.mtr_catenary_tool.dependency_detail_mtr", describeMtr()),
                centerX, y, report.mtrPresent() && report.mtrVersionOk() ? MtrTechTheme.SUCCESS : MtrTechTheme.ERROR);
        y += 14;
        context.drawCenteredTextWithShadow(textRenderer,
                Text.translatable("screen.mtr_catenary_tool.dependency_detail_msd", describeMsd()),
                centerX, y, report.msdPresent() && report.msdVersionOk() ? MtrTechTheme.SUCCESS : MtrTechTheme.ERROR);
        y += 16;
        context.drawCenteredTextWithShadow(textRenderer,
                Text.translatable("screen.mtr_catenary_tool.dependency_requirement",
                        ModCompatibility.MIN_MTR.getFriendlyString(),
                        ModCompatibility.MIN_MSD.getFriendlyString()),
                centerX, y, MtrTechTheme.TEXT_SECONDARY);
    }

    private String describeMtr() {
        if (!report.mtrPresent()) {
            return Text.translatable("screen.mtr_catenary_tool.dependency_missing").getString();
        }
        if (!report.mtrVersionOk()) {
            return Text.translatable("screen.mtr_catenary_tool.dependency_too_old", report.mtrVersion()).getString();
        }
        return Text.translatable("screen.mtr_catenary_tool.dependency_ok", report.mtrVersion()).getString();
    }

    private String describeMsd() {
        if (!report.msdPresent()) {
            return Text.translatable("screen.mtr_catenary_tool.dependency_missing").getString();
        }
        if (!report.msdVersionOk()) {
            return Text.translatable("screen.mtr_catenary_tool.dependency_too_old", report.msdVersion()).getString();
        }
        return Text.translatable("screen.mtr_catenary_tool.dependency_ok", report.msdVersion()).getString();
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
