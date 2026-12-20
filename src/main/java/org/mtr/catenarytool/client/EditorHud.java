package org.mtr.catenarytool.client;

import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.font.TextRenderer;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.text.Text;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.List;
import java.util.Locale;

/**
 * 编辑模式 HUD：顶部状态栏、左侧工具切换、右侧选中段属性、底部操作提示。
 */
public final class EditorHud {

    private EditorHud() {
    }

    public static void register() {
        HudRenderCallback.EVENT.register(EditorHud::render);
    }

    private static void render(DrawContext context, float tickDelta) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!EditorState.isActive() || client.player == null || client.options.hudHidden || client.currentScreen != null) {
            return;
        }
        TextRenderer textRenderer = client.textRenderer;
        int width = client.getWindow().getScaledWidth();
        int height = client.getWindow().getScaledHeight();
        CatenaryConfig config = CatenaryConfig.get();
        String templateName = Text.translatable("template.mtr_catenary_tool." + config.profile.template).getString();
        String templateKey = Text.translatable("hud.mtr_catenary_tool.template", templateName).getString();
        EditorState.Metrics draftMetrics = EditorState.draftMetrics();
        int highlightColor = MtrTechTheme.parseHex(config.preview.highlightColor, MtrTechTheme.ACCENT);
        int warningColor = MtrTechTheme.parseHex(config.preview.warningColor, MtrTechTheme.WARNING);
        int errorColor = MtrTechTheme.parseHex(config.preview.errorColor, MtrTechTheme.ERROR);
        int successColor = MtrTechTheme.parseHex(config.preview.catenaryColor, MtrTechTheme.SUCCESS);

        // 顶部状态栏
        context.fill(0, 0, width, 24, MtrTechTheme.BG);
        context.fill(0, 23, width, 24, MtrTechTheme.BORDER);
        context.drawTextWithShadow(textRenderer, Text.translatable("hud.mtr_catenary_tool.mode", templateKey),
                6, 5, MtrTechTheme.TEXT_PRIMARY);
        context.drawTextWithShadow(textRenderer,
                Text.translatable("hud.mtr_catenary_tool.readout", draftMetrics.lengthLabel(),
                        draftMetrics.radiusLabel(), draftMetrics.slopeLabel()),
                6, 15, MtrTechTheme.TEXT_SECONDARY);

        String compat = ClientHooks.compatibility().summary();
        Text compatText = Text.translatable("hud.mtr_catenary_tool.compat", compat);
        int compatWidth = textRenderer.getWidth(compatText);
        if (compatWidth + 18 < width) {
            context.drawTextWithShadow(textRenderer, compatText,
                    width - compatWidth - 6, 7, ClientHooks.compatibility().ok() ? MtrTechTheme.SUCCESS : MtrTechTheme.ERROR);
        }

        // 左侧工具面板
        EditorState.Tool[] tools = EditorState.Tool.values();
        int panelWidth = Math.min(116, Math.max(88, width / 5));
        int panelHeight = 22 + tools.length * 16;
        int panelX = 8;
        int panelY = 30;
        MtrTechTheme.drawPanel(context, panelX, panelY, panelWidth, panelHeight, false);
        context.drawTextWithShadow(textRenderer, Text.translatable("hud.mtr_catenary_tool.tools"),
                panelX + 6, panelY + 6, MtrTechTheme.ACCENT);
        for (int i = 0; i < tools.length; i++) {
            EditorState.Tool tool = tools[i];
            int rowY = panelY + 22 + i * 16;
            boolean selected = EditorState.getTool() == tool;
            if (selected) {
                context.fill(panelX + 4, rowY - 2, panelX + panelWidth - 4, rowY + 11, 0x3338BDF8);
            }
            context.drawTextWithShadow(textRenderer, Text.translatable(tool.translationKey()),
                    panelX + 8, rowY, selected ? MtrTechTheme.ACCENT : MtrTechTheme.TEXT_PRIMARY);
        }

        // 右侧选中段属性面板
        int rightWidth = Math.min(150, Math.max(112, width / 4));
        int rightX = width - rightWidth - 8;
        int rightY = 30;
        if (rightX > panelX + panelWidth + 8) {
            int rightHeight = 22 + 7 * 12;
            MtrTechTheme.drawPanel(context, rightX, rightY, rightWidth, rightHeight, false);
            context.drawTextWithShadow(textRenderer, Text.translatable("hud.mtr_catenary_tool.selection"),
                    rightX + 6, rightY + 6, MtrTechTheme.ACCENT);
            List<EditorState.DraftSegment> selected = EditorState.getSelectedSegments();
            String start = "-";
            String end = "-";
            String nodeCount = "-";
            String length = "-";
            String radius = "-";
            String slope = "-";
            String validText = "-";
            if (!selected.isEmpty()) {
                int totalNodes = 0;
                for (EditorState.DraftSegment segment : selected) {
                    totalNodes += segment.nodes.size();
                }
                nodeCount = String.valueOf(totalNodes);
                if (selected.size() == 1 && !selected.get(0).nodes.isEmpty()) {
                    List<EditorState.DraftNode> nodes = selected.get(0).nodes;
                    start = formatCoord(nodes.get(0));
                    end = formatCoord(nodes.get(nodes.size() - 1));
                }
                EditorState.Metrics selectedMetrics = EditorState.metricsOf(selected);
                length = selectedMetrics.lengthLabel();
                radius = selectedMetrics.radiusLabel();
                slope = selectedMetrics.slopeLabel();
                boolean allValid = true;
                for (EditorState.DraftSegment segment : selected) {
                    if (!EditorState.isSegmentValid(segment)) {
                        allValid = false;
                        break;
                    }
                }
                validText = Text.translatable(allValid
                        ? "hud.mtr_catenary_tool.valid_ok"
                        : "hud.mtr_catenary_tool.valid_bad").getString();
            }
            String[] keys = {
                    "hud.mtr_catenary_tool.field.start",
                    "hud.mtr_catenary_tool.field.end",
                    "hud.mtr_catenary_tool.field.length",
                    "hud.mtr_catenary_tool.field.radius",
                    "hud.mtr_catenary_tool.field.slope",
                    "hud.mtr_catenary_tool.field.node",
                    "hud.mtr_catenary_tool.field.valid"
            };
            String[] values = {start, end, length, radius, slope, nodeCount, validText};
            for (int i = 0; i < keys.length; i++) {
                int color = MtrTechTheme.TEXT_SECONDARY;
                if (i == keys.length - 1 && !"-".equals(values[i])) {
                    color = Text.translatable("hud.mtr_catenary_tool.valid_ok").getString().equals(values[i])
                            ? successColor : errorColor;
                }
                context.drawTextWithShadow(textRenderer, Text.translatable(keys[i], values[i]),
                        rightX + 6, rightY + 22 + i * 12, color);
            }
        }

        // 底部操作提示
        int barHeight = 18;
        int barY = height - barHeight;
        Text draftText = Text.translatable("hud.mtr_catenary_tool.draft",
                EditorState.getSegmentCount(), EditorState.getNodeCount(), EditorState.getSelectedCount(),
                EditorState.getUndoCount(), EditorState.getRedoCount());
        if (barY - 10 > panelY + panelHeight) {
            context.drawTextWithShadow(textRenderer, draftText, 4, barY - 10,
                    EditorState.isDirty() ? MtrTechTheme.ACCENT : MtrTechTheme.TEXT_SECONDARY);
        }
        context.fill(0, barY, width, height, MtrTechTheme.BG);
        context.fill(0, barY, width, barY + 1, MtrTechTheme.BORDER);
        Text hint = Text.translatable("hud.mtr_catenary_tool.hint");
        int hintWidth = textRenderer.getWidth(hint);
        if (hintWidth <= width - 8) {
            context.drawTextWithShadow(textRenderer, hint, 4, barY + 5, MtrTechTheme.TEXT_SECONDARY);
        } else {
            context.drawTextWithShadow(textRenderer, Text.translatable("hud.mtr_catenary_tool.hint_short"),
                    4, barY + 5, MtrTechTheme.TEXT_SECONDARY);
        }
    }

    private static String formatCoord(EditorState.DraftNode node) {
        return String.format(Locale.ROOT, "%.1f, %.1f, %.1f", node.x, node.y, node.z);
    }
}
