package org.mtr.catenarytool.client.screen;

import net.minecraft.block.Block;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 多候选绑定界面：列出运行期真实注册的 msd: 方块，供单个部件类别选择多个方块。
 */
public final class MsdCandidateScreen extends Screen {

    private static final int MARGIN = 14;
    private static final int CONTENT_TOP = 42;
    private static final int ROW_STEP = 28;
    private static final int FOOTER_H = 34;
    private static final int COL_GAP = 12;

    private static final Set<String> DEPRECATED_IDS = Set.of(
            "msd:catenary_node",
            "msd:catenary_node_style_2",
            "msd:short_catenary_node",
            "msd:short_catenary_node_style_2",
            "msd:electric_node",
            "msd:electric_pole_top_side",
            "msd:electric_pole_top_both_side",
            "msd:electric_pole_side",
            "msd:electric_pole_another_side",
            "msd:trans_catenary_node",
            "msd:catenary_pole",
            "msd:catenary_rack_pole",
            "msd:catenary_rack_pole_both_side",
            "msd:catenary_rack_side",
            "msd:catenary_rack_both_side",
            "msd:catenary_rack_1",
            "msd:catenary_rack_2",
            "msd:catenary_pole_top_side",
            "msd:catenary_pole_top_middle",
            "msd:short_catenary_rack_pole",
            "msd:short_catenary_rack_pole_both_side",
            "msd:short_catenary_rack",
            "msd:short_catenary_rack_side",
            "msd:short_catenary_rack_both_side"
    );

    private final SettingsScreen parent;
    private final CatenaryConfig.MsdPart part;
    private final CatenaryConfig config;
    private final List<Candidate> candidates = new ArrayList<>();
    private final List<VisibleRow> visibleRows = new ArrayList<>();
    private final Map<String, Integer> indexById = new HashMap<>();
    private int scroll;
    private int maxScroll;
    private int columns;
    private int colWidth;

    private record Candidate(String blockId, String displayName, boolean deprecated, boolean recommended,
                             boolean missing) {
    }

    private record VisibleRow(Candidate candidate, int x, int y, int width) {
    }

    public MsdCandidateScreen(SettingsScreen parent, CatenaryConfig.MsdPart part, CatenaryConfig config) {
        super(Text.translatable("settings.mtr_catenary_tool.mapping.candidates_title",
                Text.translatable("settings.mtr_catenary_tool.mapping.part." + part.id)));
        this.parent = parent;
        this.part = part;
        this.config = config;
    }

    @Override
    protected void init() {
        columns = width >= 360 ? 2 : 1;
        colWidth = Math.max(110, (width - MARGIN * 2 - COL_GAP * (columns - 1)) / columns);
        collectCandidates();
        rebuild();
    }

    private void collectCandidates() {
        candidates.clear();
        indexById.clear();
        Set<String> recommended = new HashSet<>(CatenaryConfig.MsdPart.defaultCandidates(part.id));
        recommended.addAll(part.blockIds);
        List<Identifier> ids = new ArrayList<>();
        for (Identifier id : Registries.BLOCK.getIds()) {
            if ("msd".equals(id.getNamespace())) {
                ids.add(id);
            }
        }
        ids.sort(Comparator
                .comparing((Identifier id) -> !recommended.contains("msd:" + id.getPath()))
                .thenComparing(Identifier::getPath));
        for (Identifier id : ids) {
            String blockId = "msd:" + id.getPath();
            Block block = Registries.BLOCK.get(id);
            Text name = block.getName();
            String displayName = name.getString();
            if (displayName.equals(block.getTranslationKey())) {
                displayName = id.getPath();
            }
            addCandidate(new Candidate(blockId, displayName, DEPRECATED_IDS.contains(blockId),
                    recommended.contains(blockId), false));
        }
        for (String bound : part.blockIds) {
            if (!indexById.containsKey(bound)) {
                String path = bound.substring("msd:".length());
                addCandidate(new Candidate(bound, path, DEPRECATED_IDS.contains(bound),
                        recommended.contains(bound), true));
            }
        }
    }

    private void addCandidate(Candidate candidate) {
        indexById.put(candidate.blockId(), candidates.size());
        candidates.add(candidate);
    }

    private void addFooter() {
        int y = height - 26;
        addDrawableChild(ButtonWidget.builder(
                Text.translatable("settings.mtr_catenary_tool.mapping.candidates_reset"), b -> {
                    part.blockIds = new ArrayList<>(CatenaryConfig.MsdPart.defaultCandidates(part.id));
                    refresh();
                }).dimensions(MARGIN, y, 96, 20).build());
        addDrawableChild(ButtonWidget.builder(
                Text.translatable("settings.mtr_catenary_tool.mapping.candidates_back"), b -> close())
                .dimensions(width - MARGIN - 72, y, 72, 20).build());
    }

    private void refresh() {
        scroll = Math.max(0, Math.min(maxScroll, scroll));
        rebuild();
    }

    private void rebuild() {
        clearChildren();
        visibleRows.clear();
        int available = Math.max(ROW_STEP, height - FOOTER_H - CONTENT_TOP);
        int visibleRowCount = Math.max(1, available / ROW_STEP);
        int totalRows = (candidates.size() + columns - 1) / columns;
        maxScroll = Math.max(0, totalRows - visibleRowCount);
        if (scroll > maxScroll) {
            scroll = maxScroll;
        }
        int end = Math.min(totalRows, scroll + visibleRowCount);
        for (int row = scroll; row < end; row++) {
            for (int col = 0; col < columns; col++) {
                int index = row * columns + col;
                if (index >= candidates.size()) {
                    break;
                }
                Candidate candidate = candidates.get(index);
                int x = MARGIN + col * (colWidth + COL_GAP);
                int y = CONTENT_TOP + (row - scroll) * ROW_STEP;
                visibleRows.add(new VisibleRow(candidate, x, y, colWidth));
                addDrawableChild(ButtonWidget.builder(toggleText(candidate), b -> toggle(candidate))
                        .dimensions(x, y, colWidth, 16).build());
            }
        }
        addFooter();
    }

    private Text toggleText(Candidate candidate) {
        boolean selected = part.blockIds.contains(candidate.blockId());
        return Text.literal((selected ? "[x] " : "[ ] ") + candidate.displayName());
    }

    private void toggle(Candidate candidate) {
        if (part.blockIds.contains(candidate.blockId())) {
            if (part.blockIds.size() <= 1) {
                return;
            }
            part.blockIds.remove(candidate.blockId());
        } else {
            part.blockIds.add(candidate.blockId());
        }
        refresh();
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double verticalAmount) {
        if (verticalAmount != 0 && maxScroll > 0) {
            scroll = Math.max(0, Math.min(maxScroll, scroll - (int) Math.signum(verticalAmount) * 3));
            rebuild();
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, verticalAmount);
    }

    @Override
    public void renderBackground(DrawContext context) {
        context.fill(0, 0, width, height, MtrTechTheme.BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(textRenderer, title, MARGIN, 6, MtrTechTheme.TEXT_PRIMARY);
        context.drawTextWithShadow(textRenderer,
                Text.translatable("settings.mtr_catenary_tool.mapping.candidates_header",
                        part.blockIds.size(), candidates.size()),
                MARGIN, 20, MtrTechTheme.TEXT_SECONDARY);
        context.drawTextWithShadow(textRenderer,
                Text.translatable("settings.mtr_catenary_tool.mapping.candidates_hint"),
                MARGIN, 31, MtrTechTheme.TEXT_SECONDARY);
        for (VisibleRow row : visibleRows) {
            Candidate candidate = row.candidate();
            int color = candidate.missing() ? MtrTechTheme.ERROR
                    : candidate.deprecated() ? MtrTechTheme.WARNING : MtrTechTheme.TEXT_SECONDARY;
            StringBuilder detail = new StringBuilder(candidate.blockId());
            if (candidate.deprecated()) {
                detail.append(" [").append(Text.translatable("settings.mtr_catenary_tool.mapping.candidates_deprecated").getString()).append("]");
            }
            if (candidate.missing()) {
                detail.append(" [").append(Text.translatable("settings.mtr_catenary_tool.mapping.candidates_missing").getString()).append("]");
            }
            if (candidate.recommended() && !candidate.deprecated()) {
                detail.append(" [").append(Text.translatable("settings.mtr_catenary_tool.mapping.candidates_recommended").getString()).append("]");
            }
            context.drawTextWithShadow(textRenderer, Text.literal(detail.toString()),
                    row.x() + 2, row.y() + 17, color);
        }
        if (candidates.isEmpty()) {
            context.drawTextWithShadow(textRenderer,
                    Text.translatable("settings.mtr_catenary_tool.mapping.candidates_none"),
                    MARGIN, CONTENT_TOP + 4, MtrTechTheme.WARNING);
        }
        if (maxScroll > 0) {
            String indicator = (scroll + 1) + " - " + Math.min(maxScroll + 1, (candidates.size() + columns - 1) / columns)
                    + " / " + ((candidates.size() + columns - 1) / columns);
            context.drawTextWithShadow(textRenderer, Text.literal(indicator),
                    width - MARGIN - textRenderer.getWidth(indicator), height - 42, MtrTechTheme.TEXT_SECONDARY);
        }
        context.fill(0, height - FOOTER_H, width, height - FOOTER_H + 1, MtrTechTheme.BORDER);
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    @Override
    public void close() {
        config.save();
        if (client != null) {
            client.setScreen(parent);
        }
    }
}
