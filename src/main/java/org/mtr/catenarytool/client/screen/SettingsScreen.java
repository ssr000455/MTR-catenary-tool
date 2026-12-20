package org.mtr.catenarytool.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.mtr.catenarytool.client.ClientHooks;
import org.mtr.catenarytool.client.EditorState;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 五页设置界面：预设 / 轨道与采样 / MSD 映射与锚点 / 预览与编辑 / 启动校验与安全。
 */
public final class SettingsScreen extends Screen {

    private static final int TAB_COUNT = 5;
    private static final int MARGIN = 14;
    private static final int GAP = 4;
    private static final int CONTENT_TOP = 50;

    private final Screen parent;
    private final int activeTab;
    private final CatenaryConfig config;
    private final List<Label> labels = new ArrayList<>();
    private final List<ColorSwatch> swatches = new ArrayList<>();
    private String notice = "";
    private int noticeColor = MtrTechTheme.TEXT_SECONDARY;

    private record Label(int x, int y, Supplier<Text> text, int color) {
    }

    private record ColorSwatch(int x, int y, Supplier<String> colorSupplier) {
    }

    public SettingsScreen(Screen parent) {
        this(parent, 0);
    }

    public SettingsScreen(Screen parent, int activeTab) {
        super(Text.translatable("screen.mtr_catenary_tool.settings"));
        this.parent = parent;
        this.activeTab = activeTab;
        this.config = CatenaryConfig.get();
    }

    @Override
    protected void init() {
        labels.clear();
        swatches.clear();
        notice = "";

        int tabW = tabWidth();
        int tabsWidth = tabW * TAB_COUNT + GAP * (TAB_COUNT - 1);
        int tabStart = (width - tabsWidth) / 2;
        for (int i = 0; i < TAB_COUNT; i++) {
            final int index = i;
            ButtonWidget tab = ButtonWidget.builder(tabTitle(i), b -> {
                if (index != activeTab) {
                    if (client != null) {
                        client.setScreen(new SettingsScreen(parent, index));
                    }
                }
            }).dimensions(tabStart + i * (tabW + GAP), 16, tabW, 20).build();
            addDrawableChild(tab);
        }

        int colGap = 12;
        int colW = Math.max(110, (width - MARGIN * 2 - colGap) / 2);
        int leftX = MARGIN;
        int rightX = width - MARGIN - colW;
        if (rightX < leftX + colW + colGap) {
            rightX = leftX + colW + colGap;
        }
        switch (activeTab) {
            case 0 -> buildProfilePage(leftX, rightX, colW);
            case 1 -> buildTrackPage(leftX, rightX, colW);
            case 2 -> buildMappingPage(leftX, rightX, colW);
            case 3 -> buildPreviewPage(leftX, rightX, colW);
            case 4 -> buildSafetyPage(leftX, rightX, colW);
            default -> {
            }
        }

        int footerY = height - 26;
        addButton(width / 2 - 104, footerY, 100, 20, Text.translatable("settings.mtr_catenary_tool.save"), b -> {
            if (saveAll()) {
                setNotice(Text.translatable("settings.mtr_catenary_tool.saved").getString(), MtrTechTheme.SUCCESS);
            }
        });
        addButton(width / 2 + 4, footerY, 100, 20, Text.translatable("gui.done"), b -> close());
    }

    private int tabWidth() {
        return Math.min(112, Math.max(52, (width - MARGIN * 2 - GAP * (TAB_COUNT - 1)) / TAB_COUNT));
    }

    private Text tabTitle(int index) {
        return switch (index) {
            case 0 -> Text.translatable("settings.mtr_catenary_tool.tab.profile");
            case 1 -> Text.translatable("settings.mtr_catenary_tool.tab.track");
            case 2 -> Text.translatable("settings.mtr_catenary_tool.tab.mapping");
            case 3 -> Text.translatable("settings.mtr_catenary_tool.tab.preview");
            default -> Text.translatable("settings.mtr_catenary_tool.tab.safety");
        };
    }

    // ---------- 0. 预设 Profile ----------

    private void buildProfilePage(int leftX, int rightX, int colW) {
        int y = CONTENT_TOP;
        int step = 21;
        addCycleText(leftX, y, colW, "settings.mtr_catenary_tool.profile.template",
                () -> Text.translatable("template.mtr_catenary_tool." + config.profile.template), this::nextTemplate);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.profile.mast_spacing",
                () -> config.profile.mastSpacing, v -> config.profile.mastSpacing = v, 2.0, 8.0, 96.0);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.profile.support_height",
                () -> config.profile.supportHeight, v -> config.profile.supportHeight = v, 0.1, 4.5, 7.5);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.profile.stagger",
                () -> config.profile.stagger, v -> config.profile.stagger = v, 0.05, 0.0, 0.4);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.profile.pole_offset",
                () -> config.profile.poleOffset, v -> config.profile.poleOffset = v, 0.25, 1.0, 5.0);
        y += step;
        addCycleText(leftX, y, colW, "settings.mtr_catenary_tool.profile.snap_angle",
                () -> Text.translatable("settings.mtr_catenary_tool.profile.snap_angle_value", config.profile.snapAngle), this::nextSnapAngle);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.profile.dropper_spacing",
                () -> config.profile.dropperSpacing, v -> config.profile.dropperSpacing = v, 1.0, 2.0, 12.0);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.profile.anchor_rope_length",
                () -> config.profile.anchorRopeLength, v -> config.profile.anchorRopeLength = v, 0.1, 0.0, 3.0);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.profile.design_speed",
                () -> config.profile.designSpeed, v -> config.profile.designSpeed = v, 10.0, 20.0, 250.0);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.profile.tension",
                () -> config.profile.tension, v -> config.profile.tension = v, 0.5, 2.0, 25.0);

        int ry = CONTENT_TOP;
        addLabel(rightX, ry, () -> Text.translatable("settings.mtr_catenary_tool.profile.name"), MtrTechTheme.TEXT_SECONDARY);
        TextFieldWidget nameField = new TextFieldWidget(textRenderer, rightX, ry + 10, colW, 18,
                Text.translatable("settings.mtr_catenary_tool.profile.name"));
        nameField.setMaxLength(64);
        nameField.setText(config.profile.name == null ? "" : config.profile.name);
        nameField.setChangedListener(value -> {
            config.profile.name = value;
            notice = "";
        });
        addDrawableChild(nameField);
        ry = 84;
        addButton(rightX, ry, colW, 18, Text.translatable("settings.mtr_catenary_tool.profile.save"), b -> {
            if (saveAll()) {
                setNotice(Text.translatable("settings.mtr_catenary_tool.saved").getString(), MtrTechTheme.SUCCESS);
            }
        });
        ry += 20;
        addButton(rightX, ry, colW, 18, Text.translatable("settings.mtr_catenary_tool.profile.save_as"), b -> {
            String name = config.profile.name == null ? "" : config.profile.name.trim();
            if (name.isEmpty()) {
                setNotice(Text.translatable("settings.mtr_catenary_tool.profile.name_required").getString(), MtrTechTheme.WARNING);
                return;
            }
            config.profile.name = name;
            if (saveAll()) {
                setNotice(Text.translatable("settings.mtr_catenary_tool.profile.saved_as", name).getString(), MtrTechTheme.SUCCESS);
            }
        });
        ry += 20;
        addButton(rightX, ry, colW, 18, Text.translatable("settings.mtr_catenary_tool.reset"), b -> {
            config.profile = new CatenaryConfig.Profile();
            if (client != null) {
                client.setScreen(new SettingsScreen(parent, activeTab));
            }
        });
        ry += 21;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.profile.curve_auto_densify", 18,
                () -> config.profile.curveAutoDensify, v -> config.profile.curveAutoDensify = v);
        ry += 20;
        addNumberRow(rightX, ry, "settings.mtr_catenary_tool.profile.curve_min_radius",
                () -> config.profile.curveMinRadius, v -> config.profile.curveMinRadius = v, 25.0, 100.0, 2000.0);
        ry += 20;
        addNumberRow(rightX, ry, "settings.mtr_catenary_tool.profile.section_length",
                () -> config.profile.sectionLength, v -> config.profile.sectionLength = v, 100.0, 100.0, 5000.0);
        ry += 20;
        addButton(rightX, ry, colW, 18, Text.translatable("settings.mtr_catenary_tool.assets_button"), b -> {
            if (client != null) {
                client.setScreen(new AssetLibraryScreen(this));
            }
        });
    }

    private void nextTemplate() {
        int index = CatenaryConfig.TEMPLATE_IDS.indexOf(config.profile.template);
        config.profile.template = CatenaryConfig.TEMPLATE_IDS.get((index + 1) % CatenaryConfig.TEMPLATE_IDS.size());
    }

    private void nextSnapAngle() {
        int index = CatenaryConfig.SNAP_ANGLE_OPTIONS.indexOf(String.valueOf(config.profile.snapAngle));
        String next = CatenaryConfig.SNAP_ANGLE_OPTIONS.get((index + 1) % CatenaryConfig.SNAP_ANGLE_OPTIONS.size());
        config.profile.snapAngle = Integer.parseInt(next);
    }

    // ---------- 1. 轨道与采样 ----------

    private void buildTrackPage(int leftX, int rightX, int colW) {
        int y = CONTENT_TOP;
        int step = 21;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.sampling.spacing",
                () -> config.sampling.spacing, v -> config.sampling.spacing = v, 0.5, 0.5, 5.0);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.sampling.max_interval",
                () -> config.sampling.maxInterval, v -> config.sampling.maxInterval = v, 0.5, 1.0, 12.0);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.sampling.min_segment_length",
                () -> config.sampling.minSegmentLength, v -> config.sampling.minSegmentLength = v, 0.5, 1.0, 20.0);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.sampling.max_slope",
                () -> config.sampling.maxSlope, v -> config.sampling.maxSlope = v, 1.0, 1.0, 100.0);
        y += step;
        addNumberRow(leftX, y, "settings.mtr_catenary_tool.sampling.max_angle",
                () -> config.sampling.maxAngle, v -> config.sampling.maxAngle = v, 1.0, 1.0, 180.0);
        y += step;
        addCycleText(leftX, y, colW, "settings.mtr_catenary_tool.profile.snap_angle",
                () -> Text.translatable("settings.mtr_catenary_tool.profile.snap_angle_value", config.profile.snapAngle), this::nextSnapAngle);

        int ry = CONTENT_TOP;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.sampling.show_center_line", 18,
                () -> config.sampling.showCenterLine, v -> config.sampling.showCenterLine = v);
        ry += step;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.sampling.show_tangent", 18,
                () -> config.sampling.showTangent, v -> config.sampling.showTangent = v);
        ry += step;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.sampling.show_normal", 18,
                () -> config.sampling.showNormal, v -> config.sampling.showNormal = v);
        ry += step;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.sampling.show_curvature_labels", 18,
                () -> config.sampling.showCurvatureLabels, v -> config.sampling.showCurvatureLabels = v);
        int infoY = ry + 2;
        String[] infoKeys = {
                "settings.mtr_catenary_tool.realtime.length",
                "settings.mtr_catenary_tool.realtime.radius",
                "settings.mtr_catenary_tool.realtime.slope",
                "settings.mtr_catenary_tool.realtime.masts"
        };
        for (int i = 0; i < infoKeys.length; i++) {
            final String key = infoKeys[i];
            final int index = i;
            addLabel(rightX, infoY + i * 11, () -> {
                EditorState.Metrics metrics = EditorState.draftMetrics();
                String value = switch (index) {
                    case 0 -> metrics.lengthLabel();
                    case 1 -> metrics.radiusLabel();
                    case 2 -> metrics.slopeLabel();
                    default -> String.valueOf(EditorState.supportCount());
                };
                return Text.translatable(key, value);
            }, MtrTechTheme.TEXT_SECONDARY);
        }
    }

    // ---------- 2. MSD 部件映射与锚点 ----------

    private void buildMappingPage(int leftX, int rightX, int colW) {
        List<CatenaryConfig.MsdPart> parts = config.msdMapping.parts;
        int rowStep = 46;
        int y = CONTENT_TOP;
        for (int i = 0; i < parts.size() && i < 3; i++) {
            addPartRow(leftX, y, colW, parts.get(i));
            y += rowStep;
        }
        int ry = CONTENT_TOP;
        for (int i = 3; i < parts.size() && i < 5; i++) {
            addPartRow(rightX, ry, colW, parts.get(i));
            ry += rowStep;
        }
        addButton(rightX, ry + 2, colW, 18, Text.translatable("settings.mtr_catenary_tool.mapping.calibrate"), b -> {
            if (client != null) {
                client.setScreen(new AnchorCalibrationScreen(this, config, null));
            }
        });
        addLabel(rightX, ry + 24, () -> Text.translatable("settings.mtr_catenary_tool.mapping.only_msd"),
                MtrTechTheme.TEXT_SECONDARY);
    }

    private void addPartRow(int x, int y, int w, CatenaryConfig.MsdPart part) {
        addLabel(x, y, () -> Text.translatable("settings.mtr_catenary_tool.mapping.part." + part.id)
                .append("  (").append(String.valueOf(part.blockIds.size())).append(")"), MtrTechTheme.TEXT_PRIMARY);
        addButton(x, y + 10, w, 18, candidateSummary(part), b -> {
            if (client != null) {
                client.setScreen(new MsdCandidateScreen(this, part, config));
            }
        });
        addLabel(x, y + 30, () -> Text.translatable("settings.mtr_catenary_tool.mapping.anchor_info",
                formatNumber(part.anchorX), formatNumber(part.anchorY), formatNumber(part.anchorZ),
                formatNumber(part.yawOffset), formatNumber(part.pitchOffset), formatNumber(part.rollOffset)),
                MtrTechTheme.TEXT_SECONDARY);
        addLabel(x, y + 39, () -> Text.translatable("settings.mtr_catenary_tool.mapping.range_info",
                formatNumber(part.minHeight), formatNumber(part.maxHeight),
                formatNumber(part.minSideOffset), formatNumber(part.maxSideOffset),
                Text.translatable(part.calibrated ? "settings.mtr_catenary_tool.mapping.calibrated"
                        : "settings.mtr_catenary_tool.mapping.uncalibrated").getString()),
                part.calibrated ? MtrTechTheme.SUCCESS : MtrTechTheme.WARNING);
    }

    // ---------- 3. 预览与编辑 ----------

    private void buildPreviewPage(int leftX, int rightX, int colW) {
        int y = CONTENT_TOP;
        int colorStep = 34;
        addColorRow(leftX, y, colW, "settings.mtr_catenary_tool.preview.roadbed_color",
                () -> config.preview.roadbedColor, v -> config.preview.roadbedColor = v);
        y += colorStep;
        addColorRow(leftX, y, colW, "settings.mtr_catenary_tool.preview.catenary_color",
                () -> config.preview.catenaryColor, v -> config.preview.catenaryColor = v);
        y += colorStep;
        addColorRow(leftX, y, colW, "settings.mtr_catenary_tool.preview.messenger_color",
                () -> config.preview.messengerColor, v -> config.preview.messengerColor = v);
        y += colorStep;
        addColorRow(leftX, y, colW, "settings.mtr_catenary_tool.preview.error_segment_color",
                () -> config.preview.errorSegmentColor, v -> config.preview.errorSegmentColor = v);

        int ry = CONTENT_TOP;
        int step = 17;
        addNumberRow(rightX, ry, "settings.mtr_catenary_tool.preview.ghost_opacity",
                () -> config.preview.ghostOpacity, v -> config.preview.ghostOpacity = v, 0.05, 0.1, 1.0);
        ry += step;
        addNumberRow(rightX, ry, "settings.mtr_catenary_tool.preview.line_width",
                () -> config.preview.lineWidth, v -> config.preview.lineWidth = v, 0.5, 1.0, 6.0);
        ry += step;
        addNumberRow(rightX, ry, "settings.mtr_catenary_tool.preview.undo_limit",
                () -> (double) config.preview.undoLimit, v -> config.preview.undoLimit = (int) Math.round(v), 5.0, 5.0, 200.0);
        ry += step;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.preview.conflict_highlight", 16,
                () -> config.preview.conflictHighlight, v -> config.preview.conflictHighlight = v);
        ry += step;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.preview.show_anchor_sphere", 16,
                () -> config.preview.showAnchorSphere, v -> config.preview.showAnchorSphere = v);
        ry += step;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.preview.show_connection_hint", 16,
                () -> config.preview.showConnectionHint, v -> config.preview.showConnectionHint = v);
        ry += step;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.preview.show_validation_reason", 16,
                () -> config.preview.showValidationReason, v -> config.preview.showValidationReason = v);
        ry += step;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.preview.mobile_floating_buttons", 16,
                () -> config.preview.mobileFloatingButtons, v -> config.preview.mobileFloatingButtons = v);
    }

    // ---------- 4. 启动校验与安全 ----------

    private void buildSafetyPage(int leftX, int rightX, int colW) {
        int y = CONTENT_TOP;
        int step = 18;
        addToggle(leftX, y, colW, "settings.mtr_catenary_tool.safety.check_mtr_version", 16,
                () -> config.checkbox.checkMtrVersion, v -> config.checkbox.checkMtrVersion = v);
        y += step;
        addToggle(leftX, y, colW, "settings.mtr_catenary_tool.safety.check_msd_version", 16,
                () -> config.checkbox.checkMsdVersion, v -> config.checkbox.checkMsdVersion = v);
        y += step;
        addToggle(leftX, y, colW, "settings.mtr_catenary_tool.safety.check_block_exists", 16,
                () -> config.checkbox.checkBlockExists, v -> config.checkbox.checkBlockExists = v);
        y += step;
        addToggle(leftX, y, colW, "settings.mtr_catenary_tool.safety.check_template_complete", 16,
                () -> config.checkbox.checkTemplateComplete, v -> config.checkbox.checkTemplateComplete = v);
        y += step;
        addToggle(leftX, y, colW, "settings.mtr_catenary_tool.safety.check_span_length", 16,
                () -> config.checkbox.checkSpanLength, v -> config.checkbox.checkSpanLength = v);
        y += step;
        addToggle(leftX, y, colW, "settings.mtr_catenary_tool.safety.check_anchor_points", 16,
                () -> config.checkbox.checkAnchorPoints, v -> config.checkbox.checkAnchorPoints = v);
        y += step;
        addToggle(leftX, y, colW, "settings.mtr_catenary_tool.safety.check_curve_radius", 16,
                () -> config.checkbox.checkCurveRadius, v -> config.checkbox.checkCurveRadius = v);
        y += step;
        addToggle(leftX, y, colW, "settings.mtr_catenary_tool.safety.check_collision", 16,
                () -> config.checkbox.checkCollision, v -> config.checkbox.checkCollision = v);

        int ry = CONTENT_TOP;
        int rstep = 17;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.safety.check_height_clearance", 16,
                () -> config.checkbox.checkHeightClearance, v -> config.checkbox.checkHeightClearance = v);
        ry += rstep;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.safety.check_dropper_spacing", 16,
                () -> config.checkbox.checkDropperSpacing, v -> config.checkbox.checkDropperSpacing = v);
        ry += rstep;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.safety.check_connection_nodes", 16,
                () -> config.checkbox.checkConnectionNodes, v -> config.checkbox.checkConnectionNodes = v);
        ry += rstep;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.safety.check_overlap", 16,
                () -> config.checkbox.checkOverlap, v -> config.checkbox.checkOverlap = v);
        ry += rstep;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.safety.warn_non_msd_blocks", 16,
                () -> config.checkbox.warnNonMsdBlocks, v -> config.checkbox.warnNonMsdBlocks = v);
        ry += rstep;
        addToggle(rightX, ry, colW, "settings.mtr_catenary_tool.safety.prevent_non_msd_generation", 16,
                () -> config.checkbox.preventNonMsdGeneration, v -> config.checkbox.preventNonMsdGeneration = v);
        ry += 2;
        addButton(rightX, ry, colW, 18, Text.translatable("settings.mtr_catenary_tool.safety.recheck_deps"), b -> {
            ClientHooks.refreshCompatibility();
            boolean ok = ClientHooks.compatibility().ok();
            setNotice(ClientHooks.compatibility().summary(), ok ? MtrTechTheme.SUCCESS : MtrTechTheme.ERROR);
        });
        ry += 24;
        addButton(rightX, ry, colW, 18, Text.translatable("settings.mtr_catenary_tool.safety.reset_checks"), b -> {
            config.checkbox = new CatenaryConfig.Checkbox();
            if (client != null) {
                client.setScreen(new SettingsScreen(parent, activeTab));
            }
        });
    }

    // ---------- 通用控件 ----------

    private void addLabel(int x, int y, Supplier<Text> text, int color) {
        labels.add(new Label(x, y, text, color));
    }

    private ButtonWidget addButton(int x, int y, int w, int h, Text text, ButtonWidget.PressAction action) {
        ButtonWidget button = ButtonWidget.builder(text, action).dimensions(x, y, w, h).build();
        addDrawableChild(button);
        return button;
    }

    private void addNumberRow(int x, int y, String labelKey, Supplier<Double> getter, Consumer<Double> setter,
                              double step, double min, double max) {
        addButton(x, y, 18, 18, Text.literal("-"), b -> {
            setter.accept(clamp(getter.get() - step, min, max));
            notice = "";
        });
        addButton(x + 20, y, 18, 18, Text.literal("+"), b -> {
            setter.accept(clamp(getter.get() + step, min, max));
            notice = "";
        });
        addLabel(x + 42, y + 5, () -> Text.translatable(labelKey).append(": ")
                .append(Text.literal(formatNumber(getter.get()))), MtrTechTheme.TEXT_PRIMARY);
    }

    private void addCycleText(int x, int y, int w, String labelKey, Supplier<Text> valueText, Runnable onNext) {
        ButtonWidget button = ButtonWidget.builder(cycleText(labelKey, valueText.get()), b -> {
            onNext.run();
            b.setMessage(cycleText(labelKey, valueText.get()));
            notice = "";
        }).dimensions(x, y, w, 20).build();
        addDrawableChild(button);
    }

    private Text cycleText(String labelKey, Text valueText) {
        return Text.translatable(labelKey).append(": ").append(valueText);
    }

    private void addToggle(int x, int y, int w, String labelKey, int h, BooleanSupplier getter, Consumer<Boolean> setter) {
        ButtonWidget button = ButtonWidget.builder(toggleText(labelKey, getter.getAsBoolean()), b -> {
            setter.accept(!getter.getAsBoolean());
            b.setMessage(toggleText(labelKey, getter.getAsBoolean()));
            notice = "";
        }).dimensions(x, y, w, h).build();
        addDrawableChild(button);
    }

    private Text toggleText(String labelKey, boolean on) {
        return Text.translatable(labelKey).append(": ")
                .append(Text.translatable(on ? "settings.mtr_catenary_tool.on" : "settings.mtr_catenary_tool.off"));
    }

    private void addColorRow(int x, int y, int w, String labelKey, Supplier<String> getter, Consumer<String> setter) {
        addLabel(x, y, () -> Text.translatable(labelKey), MtrTechTheme.TEXT_SECONDARY);
        TextFieldWidget field = new TextFieldWidget(textRenderer, x, y + 10, w - 26, 18, Text.translatable(labelKey));
        field.setMaxLength(7);
        field.setText(getter.get() == null ? "" : getter.get());
        field.setChangedListener(value -> {
            setter.accept(value.trim());
            notice = "";
        });
        addDrawableChild(field);
        swatches.add(new ColorSwatch(x + w - 20, y + 10, getter));
    }

    // ---------- 保存与校验 ----------

    private boolean saveAll() {
        normalizeColors();
        config.save();
        return true;
    }

    private static Text candidateSummary(CatenaryConfig.MsdPart part) {
        if (part.blockIds == null || part.blockIds.isEmpty()) {
            return Text.translatable("settings.mtr_catenary_tool.mapping.candidates_empty");
        }
        String first = part.blockIds.get(0);
        if (part.blockIds.size() == 1) {
            return Text.literal(first);
        }
        return Text.literal(first + " +" + (part.blockIds.size() - 1));
    }

    private void normalizeColors() {
        CatenaryConfig.Preview p = config.preview;
        p.roadbedColor = normalizeColor(p.roadbedColor, "#38BDF8");
        p.catenaryColor = normalizeColor(p.catenaryColor, "#22C55E");
        p.messengerColor = normalizeColor(p.messengerColor, "#F59E0B");
        p.errorSegmentColor = normalizeColor(p.errorSegmentColor, "#EF4444");
        p.highlightColor = normalizeColor(p.highlightColor, "#38BDF8");
        p.warningColor = normalizeColor(p.warningColor, "#F59E0B");
        p.errorColor = normalizeColor(p.errorColor, "#EF4444");
    }

    private static String normalizeColor(String value, String fallback) {
        int fallbackColor = MtrTechTheme.parseHex(fallback, 0xFF38BDF8);
        return MtrTechTheme.toHex(MtrTechTheme.parseHex(value, fallbackColor));
    }

    private void setNotice(String text, int color) {
        notice = text == null ? "" : text;
        noticeColor = color;
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static String formatNumber(double value) {
        if (Math.abs(value - Math.rint(value)) < 0.0001) {
            return String.format(Locale.ROOT, "%.0f", value);
        }
        if (Math.abs(value * 10.0 - Math.rint(value * 10.0)) < 0.0001) {
            return String.format(Locale.ROOT, "%.1f", value);
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    // ---------- 渲染 ----------

    @Override
    public void renderBackground(DrawContext context) {
        context.fill(0, 0, width, height, MtrTechTheme.BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(textRenderer, title, 12, 4, MtrTechTheme.TEXT_PRIMARY);
        int tabW = tabWidth();
        int tabsWidth = tabW * TAB_COUNT + GAP * (TAB_COUNT - 1);
        int tabStart = (width - tabsWidth) / 2;
        int underlineX = tabStart + activeTab * (tabW + GAP);
        context.fill(underlineX, 36, underlineX + tabW, 38, MtrTechTheme.ACCENT);
        context.fill(0, 38, width, 39, MtrTechTheme.BORDER);
        for (Label label : labels) {
            context.drawTextWithShadow(textRenderer, label.text().get(), label.x(), label.y(), label.color());
        }
        for (ColorSwatch swatch : swatches) {
            int color = MtrTechTheme.parseHex(swatch.colorSupplier().get(), 0xFF000000);
            context.fill(swatch.x(), swatch.y(), swatch.x() + 18, swatch.y() + 18, color);
            MtrTechTheme.drawBorder(context, swatch.x(), swatch.y(), 18, 18, MtrTechTheme.BORDER);
        }
        context.fill(0, height - 34, width, height - 33, MtrTechTheme.BORDER);
        if (!notice.isEmpty()) {
            context.drawTextWithShadow(textRenderer, Text.literal(notice), 14, height - 45, noticeColor);
        }
    }

    @Override
    public void close() {
        saveAll();
        if (client != null) {
            client.setScreen(parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
