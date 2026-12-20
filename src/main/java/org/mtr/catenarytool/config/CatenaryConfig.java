package org.mtr.catenarytool.config;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import org.mtr.catenarytool.MtrCatenaryTool;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * 全局配置，对应 config/mtr-catenary-tool.json。
 */
public final class CatenaryConfig {

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static CatenaryConfig instance = new CatenaryConfig();

    public Profile profile = new Profile();
    public MsdMapping msdMapping = new MsdMapping();
    public Sampling sampling = new Sampling();
    public Preview preview = new Preview();
    public Checkbox checkbox = new Checkbox();

    private CatenaryConfig() {
    }

    public static CatenaryConfig get() {
        return instance;
    }

    public static void load() {
        Path path = configPath();
        if (Files.exists(path)) {
            try {
                String json = Files.readString(path, StandardCharsets.UTF_8);
                CatenaryConfig loaded = GSON.fromJson(json, CatenaryConfig.class);
                if (loaded != null) {
                    instance = loaded;
                    instance.fillDefaults();
                }
            } catch (Exception e) {
                MtrCatenaryTool.LOGGER.warn("Failed to read config, using defaults: {}", e.getMessage());
                instance = new CatenaryConfig();
                instance.fillDefaults();
            }
        }
        instance.save();
    }

    public void save() {
        Path path = configPath();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            MtrCatenaryTool.LOGGER.warn("Failed to save config: {}", e.getMessage());
        }
    }

    private static Path configPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("mtr-catenary-tool.json");
    }

    public void fillDefaults() {
        if (profile == null) {
            profile = new Profile();
        } else {
            profile.fillDefaults();
        }
        if (msdMapping == null) {
            msdMapping = new MsdMapping();
        } else {
            msdMapping.fillDefaults();
        }
        if (sampling == null) {
            sampling = new Sampling();
        } else {
            sampling.fillDefaults();
        }
        if (preview == null) {
            preview = new Preview();
        } else {
            preview.fillDefaults();
        }
        if (checkbox == null) {
            checkbox = new Checkbox();
        }
    }

    public static boolean isMsdBlockId(String id) {
        if (id == null) {
            return false;
        }
        String value = id.trim();
        if (!value.startsWith("msd:") || value.length() <= 4) {
            return false;
        }
        return value.indexOf(':') == value.lastIndexOf(':');
    }

    private static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    public static final List<String> TEMPLATE_IDS = List.of(
            "single_track_single_arm",
            "double_track_double_arm",
            "gantry"
    );

    public static final List<String> SNAP_ANGLE_OPTIONS = List.of("4", "8", "16");

    public static final class Profile {
        public String name = "中国铁路 单线 简单链形悬挂";
        public String template = "single_track_single_arm";
        public String styleId = "";
        public double mastSpacing = 45.0;
        public double supportHeight = 6.3;
        public double stagger = 0.2;
        public double poleOffset = 2.5;
        public double dropperSpacing = 6.0;
        public double anchorRopeLength = 1.2;
        public double sectionLength = 500.0;
        public double designSpeed = 80.0;
        public double tension = 10.0;
        public int snapAngle = 8;
        public boolean curveAutoDensify = true;
        public double curveMinRadius = 250.0;

        public void fillDefaults() {
            if (name == null) {
                name = "中国铁路 单线 简单链形悬挂";
            }
            if (template == null || !TEMPLATE_IDS.contains(template)) {
                template = TEMPLATE_IDS.get(0);
            }
            if (styleId == null) {
                styleId = "";
            }
            if (snapAngle != 4 && snapAngle != 8 && snapAngle != 16) {
                snapAngle = 8;
            }
            mastSpacing = clamp(mastSpacing, 8.0, 96.0);
            supportHeight = clamp(supportHeight, 4.5, 7.5);
            stagger = clamp(stagger, 0.0, 0.4);
            poleOffset = clamp(poleOffset, 1.0, 5.0);
            dropperSpacing = clamp(dropperSpacing, 2.0, 12.0);
            anchorRopeLength = clamp(anchorRopeLength, 0.0, 3.0);
            sectionLength = clamp(sectionLength, 100.0, 5000.0);
            designSpeed = clamp(designSpeed, 20.0, 250.0);
            tension = clamp(tension, 2.0, 25.0);
            curveMinRadius = clamp(curveMinRadius, 100.0, 2000.0);
        }
    }

    public static final class MsdMapping {
        public List<MsdPart> parts = defaultParts();

        public static List<MsdPart> defaultParts() {
            List<MsdPart> list = new ArrayList<>();
            list.add(new MsdPart("pole", "立柱", 0, 0, 0,
                    0.5, 0.0, 0.5, 4.5, 7.5, 1.0, 4.0));
            list.add(new MsdPart("single_arm", "单臂", 0, 0, 0,
                    0.5, 0.0, 0.5, 5.0, 7.0, 0.0, 3.0));
            list.add(new MsdPart("double_arm", "双臂", 0, 0, 0,
                    0.5, 0.0, 0.5, 5.0, 7.0, -3.0, 3.0));
            list.add(new MsdPart("gantry", "门型", 0, 0, 0,
                    0.5, 0.0, 0.5, 5.0, 8.0, -5.0, 5.0));
            list.add(new MsdPart("node", "节点/连接点", 0, 0, 0,
                    0.5, 0.0, 0.5, 4.5, 7.5, 0.0, 0.0));
            for (MsdPart part : list) {
                part.normalizeCandidates();
            }
            return list;
        }

        public void fillDefaults() {
            if (parts == null || parts.isEmpty()) {
                parts = defaultParts();
                return;
            }
            List<MsdPart> cleaned = new ArrayList<>();
            for (MsdPart part : parts) {
                if (part == null || part.id == null) {
                    continue;
                }
                if (!ProfileTemplateIds.PART_CATEGORIES.contains(part.id)) {
                    continue;
                }
                // 禁止绑定非 MSD 资源包/方块
                part.normalizeCandidates();
                part.fillDefaults();
                cleaned.add(part);
            }
            for (MsdPart def : defaultParts()) {
                boolean present = false;
                for (MsdPart existing : cleaned) {
                    if (existing.id.equals(def.id)) {
                        present = true;
                        break;
                    }
                }
                if (!present) {
                    cleaned.add(def);
                }
            }
            parts = cleaned;
        }
    }

    public static final class ProfileTemplateIds {
        public static final List<String> PART_CATEGORIES = List.of(
                "pole", "single_arm", "double_arm", "gantry", "node"
        );

        private ProfileTemplateIds() {
        }
    }

    public static final class MsdPart {
        public String id;
        public String label;
        public List<String> blockIds = new ArrayList<>();
        /**
         * 旧版单绑定字段，仅用于配置迁移，迁移后清空。
         */
        public String blockId;
        public double yawOffset;
        public double pitchOffset;
        public double rollOffset;
        public double anchorX;
        public double anchorY;
        public double anchorZ;
        public double minHeight;
        public double maxHeight;
        public double minSideOffset;
        public double maxSideOffset;
        public boolean calibrated;

        public MsdPart() {
        }

        public MsdPart copy() {
            MsdPart copy = new MsdPart();
            copy.id = id;
            copy.label = label;
            copy.blockIds = blockIds == null ? new ArrayList<>() : new ArrayList<>(blockIds);
            copy.blockId = blockId;
            copy.yawOffset = yawOffset;
            copy.pitchOffset = pitchOffset;
            copy.rollOffset = rollOffset;
            copy.anchorX = anchorX;
            copy.anchorY = anchorY;
            copy.anchorZ = anchorZ;
            copy.minHeight = minHeight;
            copy.maxHeight = maxHeight;
            copy.minSideOffset = minSideOffset;
            copy.maxSideOffset = maxSideOffset;
            copy.calibrated = calibrated;
            return copy;
        }

        public MsdPart(String id, String label, double yawOffset, double pitchOffset, double rollOffset,
                       double anchorX, double anchorY, double anchorZ, double minHeight, double maxHeight,
                       double minSideOffset, double maxSideOffset) {
            this.id = id;
            this.label = label;
            this.yawOffset = yawOffset;
            this.pitchOffset = pitchOffset;
            this.rollOffset = rollOffset;
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.anchorZ = anchorZ;
            this.minHeight = minHeight;
            this.maxHeight = maxHeight;
            this.minSideOffset = minSideOffset;
            this.maxSideOffset = maxSideOffset;
            this.calibrated = false;
        }

        public static List<String> defaultCandidates(String partId) {
            return switch (partId == null ? "" : partId) {
                case "pole" -> List.of(
                        "msd:catenary_pole",
                        "msd:catenary_rack_pole",
                        "msd:short_catenary_rack_pole");
                case "single_arm" -> List.of(
                        "msd:catenary_with_long",
                        "msd:catenary_with_long_top",
                        "msd:catenary_with_long_counterweight",
                        "msd:catenary_with_long_counterweight_mirror");
                case "double_arm" -> List.of(
                        "msd:catenary_with_short",
                        "msd:catenary_with_short_top",
                        "msd:catenary_with_short_counterweight",
                        "msd:catenary_with_short_counterweight_mirror");
                case "gantry" -> List.of(
                        "msd:catenary_pole_top_middle",
                        "msd:catenary_pole_top_side",
                        "msd:catenary_rack_1",
                        "msd:catenary_rack_2");
                case "node" -> List.of(
                        "msd:new_catenary_node",
                        "msd:rigid_catenary_node");
                default -> List.of();
            };
        }

        public void normalizeCandidates() {
            List<String> cleaned = new ArrayList<>();
            if (blockIds != null) {
                for (String candidate : blockIds) {
                    if (!isMsdBlockId(candidate)) {
                        continue;
                    }
                    String value = candidate.trim();
                    if (!cleaned.contains(value)) {
                        cleaned.add(value);
                    }
                }
            }
            if (cleaned.isEmpty() && isMsdBlockId(blockId)) {
                cleaned.add(blockId.trim());
            }
            if (cleaned.isEmpty()) {
                cleaned.addAll(defaultCandidates(id));
            }
            blockIds = cleaned;
            blockId = null;
        }

        public String primaryBlockId() {
            return blockIds == null || blockIds.isEmpty() ? null : blockIds.get(0);
        }

        public void fillDefaults() {
            if (label == null) {
                label = id;
            }
            if (maxHeight < minHeight) {
                double tmp = minHeight;
                minHeight = maxHeight;
                maxHeight = tmp;
            }
            if (maxSideOffset < minSideOffset) {
                double tmp = minSideOffset;
                minSideOffset = maxSideOffset;
                maxSideOffset = tmp;
            }
        }
    }

    public static final class Sampling {
        public double spacing = 2.0;
        public double maxInterval = 6.0;
        public double minSegmentLength = 3.0;
        public double maxSlope = 30.0;
        public double maxAngle = 45.0;
        public boolean showCenterLine = true;
        public boolean showTangent = true;
        public boolean showNormal = true;
        public boolean showCurvatureLabels = true;

        public void fillDefaults() {
            spacing = clamp(spacing, 0.5, 5.0);
            maxInterval = clamp(maxInterval, 1.0, 12.0);
            minSegmentLength = clamp(minSegmentLength, 1.0, 20.0);
            maxSlope = clamp(maxSlope, 1.0, 100.0);
            maxAngle = clamp(maxAngle, 1.0, 180.0);
        }
    }

    public static final class Preview {
        public double ghostOpacity = 0.6;
        public String roadbedColor = "#38BDF8";
        public String catenaryColor = "#22C55E";
        public String messengerColor = "#F59E0B";
        public String errorSegmentColor = "#EF4444";
        public String highlightColor = "#38BDF8";
        public String warningColor = "#F59E0B";
        public String errorColor = "#EF4444";
        public double lineWidth = 2.0;
        public boolean conflictHighlight = true;
        public boolean showAnchorSphere = true;
        public boolean showConnectionHint = true;
        public boolean showValidationReason = true;
        public int undoLimit = 50;
        public boolean mobileFloatingButtons = true;
        public double shadowHeightOffset = 30.0;

        public void fillDefaults() {
            ghostOpacity = clamp(ghostOpacity, 0.1, 1.0);
            lineWidth = clamp(lineWidth, 1.0, 6.0);
            undoLimit = (int) clamp(undoLimit, 5, 200);
            shadowHeightOffset = clamp(shadowHeightOffset, 0.0, 100.0);
            if (roadbedColor == null) {
                roadbedColor = "#38BDF8";
            }
            if (catenaryColor == null) {
                catenaryColor = "#22C55E";
            }
            if (messengerColor == null) {
                messengerColor = "#F59E0B";
            }
            if (errorSegmentColor == null) {
                errorSegmentColor = "#EF4444";
            }
            if (highlightColor == null) {
                highlightColor = "#38BDF8";
            }
            if (warningColor == null) {
                warningColor = "#F59E0B";
            }
            if (errorColor == null) {
                errorColor = "#EF4444";
            }
        }
    }

    public static final class Checkbox {
        public boolean checkMtrVersion = true;
        public boolean checkMsdVersion = true;
        public boolean checkBlockExists = true;
        public boolean checkTemplateComplete = true;
        public boolean checkSpanLength = true;
        public boolean checkAnchorPoints = true;
        public boolean checkCurveRadius = true;
        public boolean checkHeightClearance = true;
        public boolean checkDropperSpacing = true;
        public boolean checkConnectionNodes = true;
        public boolean checkOverlap = true;
        public boolean checkCollision = true;
        public boolean warnNonMsdBlocks = true;
        public boolean preventNonMsdGeneration = true;
    }
}