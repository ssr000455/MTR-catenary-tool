package org.mtr.catenarytool.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.mtr.catenarytool.client.ClientGeneration;
import org.mtr.catenarytool.client.EditorState;
import org.mtr.catenarytool.generation.GenerationPlanner;
import org.mtr.catenarytool.generation.GenerationRequest;
import org.mtr.catenarytool.generation.PlacementSpec;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 生成前预览与确认界面：列出落地清单、切换生成范围并确认发送到服务端施工。
 */
public final class GenerationConfirmScreen extends Screen {

    private static final String[] MODES = {"all", "supports", "nodes"};

    private final Screen parent;
    private final boolean hasSelection;
    private String mode = "all";
    private boolean selectedOnly;
    private GenerationRequest request;
    private List<PlacementSpec> plan = List.of();
    private ButtonWidget modeButton;
    private ButtonWidget selectedButton;

    public GenerationConfirmScreen(Screen parent) {
        super(Text.translatable("screen.mtr_catenary_tool.generate_confirm"));
        this.parent = parent;
        this.hasSelection = EditorState.getSelectedCount() > 0;
        this.selectedOnly = hasSelection;
        rebuildPlan();
    }

    private void rebuildPlan() {
        request = ClientGeneration.buildRequest(selectedOnly, mode);
        plan = GenerationPlanner.build(request, client == null ? null : client.world);
    }

    @Override
    protected void init() {
        int y = height - 54;
        int buttonW = Math.max(70, Math.min(150, (width - 24) / 2));
        int centerX = width / 2;
        modeButton = ButtonWidget.builder(modeText(), b -> {
            mode = nextMode(mode);
            rebuildPlan();
            b.setMessage(modeText());
        }).dimensions(centerX - buttonW - 2, y, buttonW, 20).build();
        addDrawableChild(modeButton);
        selectedButton = ButtonWidget.builder(selectedText(), b -> {
            if (!hasSelection) {
                return;
            }
            selectedOnly = !selectedOnly;
            rebuildPlan();
            b.setMessage(selectedText());
        }).dimensions(centerX + 2, y, buttonW, 20).build();
        selectedButton.active = hasSelection;
        addDrawableChild(selectedButton);

        int y2 = y + 24;
        addDrawableChild(ButtonWidget.builder(Text.translatable("generate.mtr_catenary_tool.confirm"), b -> {
            if (plan.isEmpty()) {
                EditorState.setStatusMessage(Text.translatable("generate.mtr_catenary_tool.empty").getString());
                return;
            }
            EditorState.Validation validation = EditorState.validate(selectedOnly && hasSelection);
            if (!validation.valid) {
                EditorState.setStatusMessage(validation.issues.isEmpty()
                        ? Text.translatable("generate.mtr_catenary_tool.invalid").getString()
                        : validation.issues.get(0).getString());
                return;
            }
            ClientGeneration.sendRequest(request);
            if (client != null) {
                client.setScreen(parent);
            }
        }).dimensions(centerX - buttonW - 2, y2, buttonW, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("generate.mtr_catenary_tool.rollback"), b -> {
            ClientGeneration.sendRollback(-1L);
            if (client != null) {
                client.setScreen(parent);
            }
        }).dimensions(centerX + 2, y2, buttonW, 20).build());
        ButtonWidget cancel = ButtonWidget.builder(Text.translatable("generate.mtr_catenary_tool.cancel"),
                b -> close()).dimensions(centerX - 50, height - 26, 100, 20).build();
        addDrawableChild(cancel);
    }

    private static String nextMode(String current) {
        for (int i = 0; i < MODES.length; i++) {
            if (MODES[i].equals(current)) {
                return MODES[(i + 1) % MODES.length];
            }
        }
        return MODES[0];
    }

    private Text modeText() {
        return Text.translatable("generate.mtr_catenary_tool.mode",
                Text.translatable("generate.mtr_catenary_tool.mode." + mode));
    }

    private Text selectedText() {
        return Text.translatable("generate.mtr_catenary_tool.selected",
                Text.translatable(selectedOnly ? "settings.mtr_catenary_tool.on" : "settings.mtr_catenary_tool.off"));
    }

    @Override
    public void renderBackground(DrawContext context) {
        context.fill(0, 0, width, height, MtrTechTheme.BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        int x = 16;
        int y = 18;
        context.drawTextWithShadow(textRenderer, title, x, y, MtrTechTheme.TEXT_PRIMARY);
        y += 18;
        int supports = 0;
        int nodes = 0;
        Map<String, Integer> blockCounts = new LinkedHashMap<>();
        for (PlacementSpec placement : plan) {
            if ("node".equals(placement.partId)) {
                nodes++;
            } else if ("pole".equals(placement.partId) || "single_arm".equals(placement.partId)
                    || "double_arm".equals(placement.partId) || "gantry".equals(placement.partId)) {
                supports++;
            }
            blockCounts.merge(placement.blockId, 1, Integer::sum);
        }
        context.drawTextWithShadow(textRenderer, Text.translatable("generate.mtr_catenary_tool.summary",
                String.valueOf(supports), String.valueOf(nodes), String.valueOf(plan.size())),
                x, y, MtrTechTheme.ACCENT);
        y += 14;
        StringBuilder blocks = new StringBuilder();
        int shown = 0;
        for (Map.Entry<String, Integer> entry : blockCounts.entrySet()) {
            if (shown++ >= 3) {
                blocks.append(" ...");
                break;
            }
            if (blocks.length() > 0) {
                blocks.append(", ");
            }
            blocks.append(entry.getKey()).append(" x").append(entry.getValue());
        }
        if (blocks.length() == 0) {
            blocks.append("-");
        }
        context.drawTextWithShadow(textRenderer,
                Text.translatable("generate.mtr_catenary_tool.blocks", blocks.toString()),
                x, y, MtrTechTheme.TEXT_SECONDARY);
        y += 14;
        context.drawTextWithShadow(textRenderer,
                Text.translatable("generate.mtr_catenary_tool.hint"),
                x, y, MtrTechTheme.TEXT_SECONDARY);
        y += 14;
        org.mtr.catenarytool.config.CatenaryConfig cfg = org.mtr.catenarytool.config.CatenaryConfig.get();
        context.drawTextWithShadow(textRenderer,
                Text.translatable("generate.mtr_catenary_tool.profile",
                        String.format(Locale.ROOT, "%.0f", cfg.profile.designSpeed),
                        String.format(Locale.ROOT, "%.1f", cfg.profile.tension),
                        String.format(Locale.ROOT, "%.1f", cfg.profile.dropperSpacing),
                        String.format(Locale.ROOT, "%.1f", cfg.profile.anchorRopeLength)),
                x, y, MtrTechTheme.TEXT_SECONDARY);
        y += 14;
        context.drawTextWithShadow(textRenderer,
                Text.translatable("generate.mtr_catenary_tool.profile_section",
                        String.format(Locale.ROOT, "%.0f", cfg.profile.sectionLength)),
                x, y, MtrTechTheme.TEXT_SECONDARY);
        y += 16;
        int listed = 0;
        for (PlacementSpec placement : plan) {
            if (listed >= Math.max(1, (height - 140) / 12)) {
                break;
            }
            String line = Text.translatable("generate.mtr_catenary_tool.block_line",
                    placement.blockId, placement.x, placement.y, placement.z,
                    String.format(Locale.ROOT, "%.0f", placement.yaw)).getString();
            String trimmed = textRenderer.trimToWidth(line, width - 32);
            context.drawTextWithShadow(textRenderer, trimmed, x, y, MtrTechTheme.TEXT_SECONDARY);
            y += 12;
            listed++;
        }
        if (plan.isEmpty()) {
            context.drawTextWithShadow(textRenderer, Text.translatable("generate.mtr_catenary_tool.empty"),
                    x, y, MtrTechTheme.WARNING);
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
