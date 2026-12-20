package org.mtr.catenarytool.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.text.Text;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;

/**
 * 锚点可视化校准屏：通过数值微调与双视图预览校准各 MSD 部件的锚点、旋转与高度/侧偏范围，
 * 保存后将校准结果写回配置并标记为已校准，从而解锁生成按钮。
 */
public final class AnchorCalibrationScreen extends Screen {

    private static final int MARGIN = 14;
    private static final int COL_GAP = 12;
    private static final int ROW_H = 18;
    private static final int ROW_STEP = 22;

    private final Screen parent;
    private final Runnable closeSave;
    private final Consumer<List<CatenaryConfig.MsdPart>> calibratedSave;
    private final List<CatenaryConfig.MsdPart> parts = new ArrayList<>();
    private final List<Row> rows = new ArrayList<>();
    private final Set<CatenaryConfig.MsdPart> touched = Collections.newSetFromMap(new IdentityHashMap<>());
    private int selectedIndex;
    private int mode;
    private String notice = "";
    private int noticeColor = MtrTechTheme.TEXT_SECONDARY;
    private int colW;
    private int leftX;
    private int rightX;
    private int modeY;
    private int previewTop;
    private int modeW;
    private Row activeSlider;

    private record Row(int y, int sliderX, int sliderW, int labelX, int labelW, int valueX, int valueW,
                       DoubleSupplier getter, Consumer<Double> setter, double step, double min, double max,
                       String labelKey) {
    }

    public AnchorCalibrationScreen(SettingsScreen parent, CatenaryConfig config, CatenaryConfig.MsdPart initial) {
        this(parent, config == null || config.msdMapping == null ? null : config.msdMapping.parts,
                initial, Text.translatable("settings.mtr_catenary_tool.calibration.title"),
                config == null ? () -> {
                } : config::save,
                newParts -> {
                    if (config != null) {
                        config.save();
                    }
                });
    }

    public AnchorCalibrationScreen(Screen parent, List<CatenaryConfig.MsdPart> sourceParts,
                                   CatenaryConfig.MsdPart initial, Text title,
                                   Runnable closeSave,
                                   Consumer<List<CatenaryConfig.MsdPart>> calibratedSave) {
        super(title);
        this.parent = parent;
        this.closeSave = closeSave == null ? () -> {
        } : closeSave;
        this.calibratedSave = calibratedSave == null ? newParts -> {
        } : calibratedSave;
        if (sourceParts != null) {
            for (CatenaryConfig.MsdPart part : sourceParts) {
                if (part != null) {
                    parts.add(part);
                }
            }
        }
        if (initial != null) {
            int index = parts.indexOf(initial);
            if (index >= 0) {
                selectedIndex = index;
            }
        }
    }

    @Override
    protected void init() {
        activeSlider = null;
        colW = Math.max(110, (width - MARGIN * 2 - COL_GAP) / 2);
        leftX = MARGIN;
        rightX = width - MARGIN - colW;
        if (rightX < leftX + colW + COL_GAP) {
            rightX = leftX + colW + COL_GAP;
        }

        int cols = Math.min(parts.size(), Math.max(1, (width - MARGIN * 2 + 4) / 68));
        int partRows = 0;
        if (!parts.isEmpty()) {
            cols = Math.max(1, cols);
            partRows = (parts.size() + cols - 1) / cols;
            int partW = Math.max(44, (width - MARGIN * 2 - (cols - 1) * 4) / cols);
            for (int i = 0; i < parts.size(); i++) {
                final int index = i;
                CatenaryConfig.MsdPart part = parts.get(i);
                int col = i % cols;
                int row = i / cols;
                Text label = Text.translatable("settings.mtr_catenary_tool.mapping.part." + part.id);
                ButtonWidget button = ButtonWidget.builder(label, b -> {
                    if (selectedIndex != index) {
                        selectedIndex = index;
                        rebuild();
                    }
                }).dimensions(MARGIN + col * (partW + 4), 28 + row * 20, partW, 18).build();
                button.active = index != selectedIndex;
                addDrawableChild(button);
            }
        }

        modeY = 28 + partRows * 20 + 4;
        previewTop = modeY + 20;
        modeW = Math.max(64, (colW - 4) / 2);

        int footerY = height - 24;
        int footerW = Math.max(72, (width - MARGIN * 2 - 8) / 3);
        addDrawableChild(ButtonWidget.builder(
                Text.translatable("settings.mtr_catenary_tool.calibration.save_calibrated"), b -> saveCalibrated())
                .dimensions(MARGIN, footerY, footerW, 20).build());
        addDrawableChild(ButtonWidget.builder(
                Text.translatable("settings.mtr_catenary_tool.calibration.reset_part"), b -> resetSelected())
                .dimensions(MARGIN + footerW + 4, footerY, footerW, 20).build());
        addDrawableChild(ButtonWidget.builder(
                Text.translatable("settings.mtr_catenary_tool.mapping.candidates_back"), b -> close())
                .dimensions(width - MARGIN - footerW, footerY, footerW, 20).build());

        buildRows();
    }

    private CatenaryConfig.MsdPart selected() {
        if (parts.isEmpty()) {
            return null;
        }
        selectedIndex = Math.max(0, Math.min(parts.size() - 1, selectedIndex));
        return parts.get(selectedIndex);
    }

    private void rebuild() {
        activeSlider = null;
        clearChildren();
        init();
    }

    private void clearNotice() {
        notice = "";
        noticeColor = MtrTechTheme.TEXT_SECONDARY;
    }

    private void buildRows() {
        rows.clear();
        CatenaryConfig.MsdPart part = selected();
        if (part == null) {
            return;
        }
        int y = previewTop + 4;
        int contentX = rightX + (ROW_H + 2) * 2 + 4;
        int avail = Math.max(0, rightX + colW - contentX);
        int valueW = Math.min(48, Math.max(30, avail / 4));
        int labelW = Math.min(64, Math.max(24, avail / 4));
        int valueX = rightX + colW - valueW;
        int sliderX = contentX + labelW + 4;
        int sliderW = Math.max(16, valueX - 4 - sliderX);
        if (mode == 0) {
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "anchor_x", () -> part.anchorX, v -> part.anchorX = v, 0.05, -2.0, 4.0);
            y += ROW_STEP;
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "anchor_y", () -> part.anchorY, v -> part.anchorY = v, 0.05, -2.0, 10.0);
            y += ROW_STEP;
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "anchor_z", () -> part.anchorZ, v -> part.anchorZ = v, 0.05, -2.0, 4.0);
            y += ROW_STEP;
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "yaw", () -> part.yawOffset, v -> part.yawOffset = v, 5.0, -180.0, 180.0);
            y += ROW_STEP;
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "pitch", () -> part.pitchOffset, v -> part.pitchOffset = v, 5.0, -90.0, 90.0);
            y += ROW_STEP;
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "roll", () -> part.rollOffset, v -> part.rollOffset = v, 5.0, -90.0, 90.0);
        } else {
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "min_height", () -> part.minHeight, v -> part.minHeight = v, 0.1, 0.0, 16.0);
            y += ROW_STEP;
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "max_height", () -> part.maxHeight, v -> part.maxHeight = v, 0.1, 0.0, 16.0);
            y += ROW_STEP;
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "min_side", () -> part.minSideOffset, v -> part.minSideOffset = v, 0.1, -8.0, 8.0);
            y += ROW_STEP;
            addRow(part, y, contentX, labelW, sliderX, sliderW, valueX, valueW, "max_side", () -> part.maxSideOffset, v -> part.maxSideOffset = v, 0.1, -8.0, 8.0);
        }
    }

    private void addRow(CatenaryConfig.MsdPart part, int y, int labelX, int labelW, int sliderX, int sliderW,
                        int valueX, int valueW, String field, DoubleSupplier getter, Consumer<Double> setter,
                        double step, double min, double max) {
        double lo = Math.min(min, max);
        double hi = Math.max(min, max);
        Runnable changed = () -> {
            part.calibrated = false;
            touched.add(part);
            clearNotice();
        };
        addDrawableChild(ButtonWidget.builder(Text.literal("-"), b -> {
            setter.accept(snap(clamp(getter.getAsDouble() - step, lo, hi), step, lo, hi));
            changed.run();
        }).dimensions(rightX, y, ROW_H, ROW_H).build());
        addDrawableChild(ButtonWidget.builder(Text.literal("+"), b -> {
            setter.accept(snap(clamp(getter.getAsDouble() + step, lo, hi), step, lo, hi));
            changed.run();
        }).dimensions(rightX + ROW_H + 2, y, ROW_H, ROW_H).build());
        rows.add(new Row(y, sliderX, sliderW, labelX, labelW, valueX, valueW, getter, setter, step, lo, hi,
                "settings.mtr_catenary_tool.calibration.field." + field));
    }

    private void applySlider(Row row, double mouseX) {
        double t = clamp((mouseX - row.sliderX()) / Math.max(1.0, row.sliderW() - 1.0), 0.0, 1.0);
        double raw = row.min() + t * (row.max() - row.min());
        row.setter().accept(snap(raw, row.step(), row.min(), row.max()));
        CatenaryConfig.MsdPart part = selected();
        if (part != null) {
            part.calibrated = false;
            touched.add(part);
        }
        clearNotice();
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            if (hitMode(mouseX, mouseY, 0)) {
                if (mode != 0) {
                    mode = 0;
                    rebuild();
                }
                return true;
            }
            if (hitMode(mouseX, mouseY, 1)) {
                if (mode != 1) {
                    mode = 1;
                    rebuild();
                }
                return true;
            }
            for (Row row : rows) {
                if (mouseX >= row.sliderX() - 2 && mouseX <= row.sliderX() + row.sliderW() + 2
                        && mouseY >= row.y() - 3 && mouseY <= row.y() + ROW_H + 3) {
                    activeSlider = row;
                    applySlider(row, mouseX);
                    return true;
                }
            }
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (activeSlider != null && button == 0) {
            applySlider(activeSlider, mouseX);
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (activeSlider != null && button == 0) {
            activeSlider = null;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    private boolean hitMode(double mouseX, double mouseY, int index) {
        int x = index == 0 ? leftX : leftX + modeW + 4;
        return mouseX >= x && mouseX <= x + modeW && mouseY >= modeY && mouseY <= modeY + 16;
    }

    private void resetSelected() {
        CatenaryConfig.MsdPart part = selected();
        if (part == null) {
            return;
        }
        CatenaryConfig.MsdPart def = null;
        for (CatenaryConfig.MsdPart candidate : CatenaryConfig.MsdMapping.defaultParts()) {
            if (candidate.id.equals(part.id)) {
                def = candidate;
                break;
            }
        }
        if (def == null) {
            return;
        }
        part.label = def.label;
        part.blockIds = def.blockIds == null ? new ArrayList<>() : new ArrayList<>(def.blockIds);
        part.blockId = def.blockId;
        part.anchorX = def.anchorX;
        part.anchorY = def.anchorY;
        part.anchorZ = def.anchorZ;
        part.yawOffset = def.yawOffset;
        part.pitchOffset = def.pitchOffset;
        part.rollOffset = def.rollOffset;
        part.minHeight = def.minHeight;
        part.maxHeight = def.maxHeight;
        part.minSideOffset = def.minSideOffset;
        part.maxSideOffset = def.maxSideOffset;
        part.calibrated = false;
        touched.remove(part);
        notice = Text.translatable("settings.mtr_catenary_tool.calibration.reset_done").getString();
        noticeColor = MtrTechTheme.WARNING;
        rebuild();
    }

    private void saveCalibrated() {
        for (CatenaryConfig.MsdPart part : parts) {
            if (part.minHeight > part.maxHeight) {
                double temp = part.minHeight;
                part.minHeight = part.maxHeight;
                part.maxHeight = temp;
            }
            if (part.minSideOffset > part.maxSideOffset) {
                double temp = part.minSideOffset;
                part.minSideOffset = part.maxSideOffset;
                part.maxSideOffset = temp;
            }
            part.normalizeCandidates();
            if (touched.contains(part)) {
                part.calibrated = true;
            }
        }
        touched.clear();
        calibratedSave.accept(parts);
        notice = Text.translatable("settings.mtr_catenary_tool.calibration.saved").getString();
        noticeColor = MtrTechTheme.SUCCESS;
        rebuild();
    }

    @Override
    public void close() {
        closeSave.run();
        if (client != null) {
            client.setScreen(parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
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
                Text.translatable("settings.mtr_catenary_tool.calibration.hint"),
                MARGIN, 17, MtrTechTheme.TEXT_SECONDARY);

        drawModeButton(context, leftX, modeY, modeW, 16, 0, mouseX, mouseY);
        drawModeButton(context, leftX + modeW + 4, modeY, modeW, 16, 1, mouseX, mouseY);

        CatenaryConfig.MsdPart part = selected();
        int previewBottom = height - 30;
        if (part != null) {
            drawTrimmed(context,
                    Text.translatable("settings.mtr_catenary_tool.mapping.part." + part.id).getString(),
                    rightX, modeY + 4, colW, MtrTechTheme.TEXT_PRIMARY);
            drawPreview(context, part, leftX, previewTop, colW, previewBottom - previewTop);
            String status = Text.translatable(part.calibrated
                    ? "settings.mtr_catenary_tool.mapping.calibrated"
                    : "settings.mtr_catenary_tool.mapping.uncalibrated").getString();
            drawTrimmed(context, status, rightX, modeY + 14, colW,
                    part.calibrated ? MtrTechTheme.SUCCESS : MtrTechTheme.WARNING);
        }
        for (Row row : rows) {
            drawTrimmed(context,
                    Text.translatable(row.labelKey()).getString(),
                    row.labelX(), row.y() + 5, row.labelW(), MtrTechTheme.TEXT_SECONDARY);
            drawSlider(context, row, activeSlider == row);
            String value = format(row.getter().getAsDouble());
            String shown = textRenderer.getWidth(value) > row.valueW()
                    ? textRenderer.trimToWidth(value, Math.max(0, row.valueW() - textRenderer.getWidth("..."))) + "..."
                    : value;
            context.drawTextWithShadow(textRenderer, shown,
                    row.valueX() + row.valueW() - textRenderer.getWidth(shown), row.y() + 5,
                    MtrTechTheme.TEXT_PRIMARY);
        }
        if (!notice.isEmpty()) {
            drawTrimmed(context, notice, MARGIN, height - 34, width - MARGIN * 2, noticeColor);
        }
    }

    private void drawModeButton(DrawContext context, int x, int y, int w, int h, int index, int mouseX, int mouseY) {
        boolean active = mode == index;
        boolean hover = mouseX >= x && mouseX <= x + w && mouseY >= y && mouseY <= y + h;
        int fill = active ? MtrTechTheme.BUTTON_ACTIVE : hover ? MtrTechTheme.BUTTON_HOVER : MtrTechTheme.BUTTON_BG;
        int border = active ? MtrTechTheme.ACCENT : MtrTechTheme.BORDER;
        MtrTechTheme.drawRoundedPanel(context, x, y, w, h, 3, fill, border);
        String label = Text.translatable(index == 0
                ? "settings.mtr_catenary_tool.calibration.mode_anchor"
                : "settings.mtr_catenary_tool.calibration.mode_range").getString();
        if (textRenderer.getWidth(label) > w - 6) {
            label = textRenderer.trimToWidth(label, Math.max(0, w - 6 - textRenderer.getWidth("..."))) + "...";
        }
        context.drawTextWithShadow(textRenderer, label,
                x + (w - textRenderer.getWidth(label)) / 2, y + (h - 8) / 2,
                active ? MtrTechTheme.ACCENT : MtrTechTheme.TEXT_SECONDARY);
    }

    private void drawSlider(DrawContext context, Row row, boolean active) {
        int trackY = row.y() + 5;
        int x = row.sliderX();
        int w = row.sliderW();
        MtrTechTheme.drawRoundedFill(context, x, trackY, w, 8, 4, MtrTechTheme.SLIDER_TRACK);
        double span = row.max() - row.min();
        double t = span <= 0.0 ? 0.0 : clamp((row.getter().getAsDouble() - row.min()) / span, 0.0, 1.0);
        int knob = x + (int) Math.round(t * (w - 8));
        int fillW = knob - x + 4;
        if (fillW > 0) {
            MtrTechTheme.drawRoundedFill(context, x, trackY, Math.min(w, fillW), 8, 4,
                    active ? MtrTechTheme.ACCENT : MtrTechTheme.withOpacity(MtrTechTheme.ACCENT, 0.75));
        }
        MtrTechTheme.drawRoundedFill(context, knob, trackY - 2, 8, 12, 3,
                active ? MtrTechTheme.TEXT_PRIMARY : MtrTechTheme.ACCENT);
    }

    private void drawTrimmed(DrawContext context, String text, int x, int y, int maxWidth, int color) {
        if (maxWidth <= 0) {
            return;
        }
        String shown = text == null ? "" : text;
        if (textRenderer.getWidth(shown) > maxWidth) {
            shown = textRenderer.trimToWidth(shown,
                    Math.max(0, maxWidth - textRenderer.getWidth("..."))) + "...";
        }
        context.drawTextWithShadow(textRenderer, shown, x, y, color);
    }

    private void drawPreview(DrawContext context, CatenaryConfig.MsdPart part, int x, int y, int w, int h) {
        MtrTechTheme.drawRoundedPanel(context, x, y, w, h, 4, MtrTechTheme.PANEL_BG, MtrTechTheme.BORDER);
        if (h < 60) {
            return;
        }
        int pad = 6;
        int half = (h - pad * 3) / 2;
        drawTopView(context, part, x + pad, y + pad, w - pad * 2, half);
        drawSideView(context, part, x + pad, y + pad * 2 + half, w - pad * 2, half);
    }

    private void drawTopView(DrawContext context, CatenaryConfig.MsdPart part, int x, int y, int w, int h) {
        context.fill(x, y, x + w, y + h, MtrTechTheme.SLIDER_TRACK);
        context.drawBorder(x, y, w, h, MtrTechTheme.BORDER);
        int cx = x + w / 2;
        int cy = y + h / 2;
        double scale = Math.max(6.0, Math.min(w, h) / 8.0);
        drawGrid(context, x, y, w, h, cx, cy, scale);
        int ax = cx + (int) Math.round(part.anchorX * scale);
        int ay = cy + (int) Math.round(part.anchorZ * scale);
        double yaw = Math.toRadians(part.yawOffset);
        int dirX = (int) Math.round(Math.sin(yaw) * 16);
        int dirZ = (int) Math.round(Math.cos(yaw) * 16);
        context.fill(cx - 1, cy - 1, cx + 2, cy + 2, MtrTechTheme.TEXT_PRIMARY);
        context.drawHorizontalLine(Math.min(ax, cx), Math.max(ax, cx), ay, MtrTechTheme.withOpacity(MtrTechTheme.ACCENT, 0.5));
        context.drawVerticalLine(ax, Math.min(ay, cy), Math.max(ay, cy), MtrTechTheme.withOpacity(MtrTechTheme.ACCENT, 0.5));
        context.drawHorizontalLine(Math.min(cx, cx + dirX), Math.max(cx, cx + dirX),
                cy + dirZ, MtrTechTheme.WARNING);
        context.drawVerticalLine(cx + dirX, Math.min(cy, cy + dirZ), Math.max(cy, cy + dirZ), MtrTechTheme.WARNING);
        context.fill(ax - 2, ay - 2, ax + 3, ay + 3, MtrTechTheme.ACCENT);
        context.drawTextWithShadow(textRenderer,
                Text.translatable("settings.mtr_catenary_tool.calibration.view_top"),
                x + 3, y + 3, MtrTechTheme.TEXT_SECONDARY);
    }

    private void drawSideView(DrawContext context, CatenaryConfig.MsdPart part, int x, int y, int w, int h) {
        context.fill(x, y, x + w, y + h, MtrTechTheme.SLIDER_TRACK);
        context.drawBorder(x, y, w, h, MtrTechTheme.BORDER);
        int cx = x + w / 2;
        int baseY = y + h - 8;
        double scale = Math.max(5.0, Math.min(w / 10.0, (h - 14) / 10.0));
        context.drawHorizontalLine(x + 2, x + w - 2, baseY, MtrTechTheme.BORDER);
        context.drawVerticalLine(cx, y + 4, baseY, MtrTechTheme.BORDER);
        int minH = baseY - (int) Math.round(part.minHeight * scale);
        int maxH = baseY - (int) Math.round(part.maxHeight * scale);
        context.fill(x + 4, Math.max(y + 3, maxH), x + w - 4, Math.max(y + 3, maxH) + 1, MtrTechTheme.SUCCESS);
        context.fill(x + 4, Math.max(y + 3, minH), x + w - 4, Math.max(y + 3, minH) + 1, MtrTechTheme.WARNING);
        int ax = cx + (int) Math.round(part.anchorX * scale);
        int ay = baseY - (int) Math.round(part.anchorY * scale);
        int side = cx + (int) Math.round(part.maxSideOffset * scale);
        context.fill(side, baseY - 4, side + 1, baseY + 4, MtrTechTheme.WARNING);
        context.fill(ax - 2, ay - 2, ax + 3, ay + 3, MtrTechTheme.ACCENT);
        context.drawVerticalLine(cx, Math.max(y + 3, Math.min(baseY, ay)), baseY,
                MtrTechTheme.withOpacity(MtrTechTheme.ACCENT, 0.5));
        context.drawHorizontalLine(Math.min(cx, ax), Math.max(cx, ax), ay,
                MtrTechTheme.withOpacity(MtrTechTheme.ACCENT, 0.5));
        context.drawTextWithShadow(textRenderer,
                Text.translatable("settings.mtr_catenary_tool.calibration.view_side"),
                x + 3, y + 3, MtrTechTheme.TEXT_SECONDARY);
    }

    private void drawGrid(DrawContext context, int x, int y, int w, int h, int cx, int cy, double scale) {
        int stepPx = Math.max(6, (int) Math.round(scale));
        int color = MtrTechTheme.withOpacity(MtrTechTheme.BORDER, 0.35);
        int startX = Math.floorMod(cx - x, stepPx);
        int startY = Math.floorMod(cy - y, stepPx);
        for (int gx = startX; gx < w; gx += stepPx) {
            context.drawVerticalLine(x + gx, y, y + h - 1, color);
        }
        for (int gy = startY; gy < h; gy += stepPx) {
            context.drawHorizontalLine(x, x + w - 1, y + gy, color);
        }
    }

    private static double snap(double value, double step, double min, double max) {
        double snapped = step <= 0.0 ? value : Math.round(value / step) * step;
        return clamp(Math.round(snapped * 10000.0) / 10000.0, min, max);
    }

    private static double clamp(double value, double min, double max) {
        if (min > max) {
            double temp = min;
            min = max;
            max = temp;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static String format(double value) {
        if (Math.abs(value - Math.round(value)) < 0.0001) {
            return Long.toString(Math.round(value));
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }
}