package org.mtr.catenarytool.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

/**
 * 数值直接输入与步进微调屏：用于节点坐标/朝向、路径端点与弯曲度等参数。
 */
public final class NumericEditScreen extends Screen {

    private static final int MARGIN = 16;

    public static final class Field {
        public final String labelKey;
        public final double value;
        public final double min;
        public final double max;
        public final double step;

        public Field(String labelKey, double value, double min, double max, double step) {
            this.labelKey = labelKey;
            this.value = value;
            this.min = min;
            this.max = max;
            this.step = step;
        }
    }

    private final Screen parent;
    private final List<Field> fields;
    private final Consumer<double[]> onApply;
    private final double[] values;
    private final List<TextFieldWidget> inputs = new ArrayList<>();
    private String notice = "";
    private int noticeColor = MtrTechTheme.TEXT_SECONDARY;
    private int labelW;
    private int fieldW;

    public NumericEditScreen(Screen parent, Text title, List<Field> fields, Consumer<double[]> onApply) {
        super(title);
        this.parent = parent;
        this.fields = fields == null ? List.of() : fields;
        this.onApply = onApply == null ? values -> {
        } : onApply;
        this.values = new double[this.fields.size()];
        for (int i = 0; i < this.fields.size(); i++) {
            values[i] = this.fields.get(i).value;
        }
    }

    private static String tr(String key, Object... args) {
        return Text.translatable(key, args).getString();
    }

    @Override
    protected void init() {
        inputs.clear();
        labelW = Math.min(110, Math.max(60, width / 4));
        fieldW = Math.min(90, Math.max(50, width - MARGIN * 2 - labelW - 56));
        int y = 40;
        for (int i = 0; i < fields.size(); i++) {
            final int index = i;
            Field field = fields.get(i);
            addDrawableChild(ButtonWidget.builder(Text.literal("-"), b -> stepValue(index, -field.step))
                    .dimensions(MARGIN + labelW, y, 20, 18).build());
            TextFieldWidget input = new TextFieldWidget(textRenderer, MARGIN + labelW + 23, y, fieldW, 18,
                    Text.translatable(field.labelKey));
            input.setMaxLength(24);
            input.setText(format(values[index]));
            input.setChangedListener(value -> {
                try {
                    double parsed = Double.parseDouble(value.trim());
                    if (Double.isFinite(parsed)) {
                        values[index] = parsed;
                    }
                } catch (NumberFormatException ignored) {
                }
            });
            inputs.add(input);
            addDrawableChild(input);
            addDrawableChild(ButtonWidget.builder(Text.literal("+"), b -> stepValue(index, field.step))
                    .dimensions(MARGIN + labelW + 26 + fieldW, y, 20, 18).build());
            y += 24;
        }
        int footerY = height - 26;
        int buttonW = Math.max(70, Math.min(110, (width - MARGIN * 2 - 6) / 2));
        int centerX = width / 2;
        addDrawableChild(ButtonWidget.builder(Text.translatable("ui.mtr_catenary_tool.confirm"), b -> apply())
                .dimensions(centerX - buttonW - 2, footerY, buttonW, 20).build());
        addDrawableChild(ButtonWidget.builder(Text.translatable("ui.mtr_catenary_tool.cancel"), b -> close())
                .dimensions(centerX + 2, footerY, buttonW, 20).build());
    }

    private void stepValue(int index, double delta) {
        if (index < 0 || index >= fields.size()) {
            return;
        }
        Field field = fields.get(index);
        values[index] = clamp(values[index] + delta, field.min, field.max);
        if (index < inputs.size()) {
            inputs.get(index).setText(format(values[index]));
        }
        notice = "";
    }

    private void apply() {
        for (int i = 0; i < fields.size(); i++) {
            String text = i < inputs.size() ? inputs.get(i).getText().trim() : "";
            try {
                double parsed = Double.parseDouble(text);
                if (!Double.isFinite(parsed)) {
                    throw new NumberFormatException();
                }
                Field field = fields.get(i);
                values[i] = clamp(parsed, field.min, field.max);
            } catch (NumberFormatException e) {
                notice = tr("numeric.invalid");
                noticeColor = MtrTechTheme.ERROR;
                return;
            }
        }
        onApply.accept(values);
        if (client != null) {
            client.setScreen(parent);
        }
    }

    private static double clamp(double value, double min, double max) {
        double lo = Math.min(min, max);
        double hi = Math.max(min, max);
        return Math.max(lo, Math.min(hi, value));
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    @Override
    public void renderBackground(DrawContext context) {
        context.fill(0, 0, width, height, MtrTechTheme.BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(textRenderer, title, MARGIN, 10, MtrTechTheme.TEXT_PRIMARY);
        int y = 40;
        for (Field field : fields) {
            String label = tr(field.labelKey);
            if (textRenderer.getWidth(label) > labelW - 2) {
                label = textRenderer.trimToWidth(label, labelW - 2);
            }
            context.drawTextWithShadow(textRenderer, label, MARGIN, y + 5, MtrTechTheme.TEXT_SECONDARY);
            context.drawTextWithShadow(textRenderer,
                    String.format(Locale.ROOT, "[%.2f~%.2f]", field.min, field.max),
                    MARGIN + labelW + 26 + fieldW + 24, y + 5, MtrTechTheme.TEXT_SECONDARY);
            y += 24;
        }
        if (!notice.isEmpty()) {
            context.drawTextWithShadow(textRenderer, notice, MARGIN, height - 42, noticeColor);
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
