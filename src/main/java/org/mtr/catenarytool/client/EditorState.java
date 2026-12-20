package org.mtr.catenarytool.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.MinecraftClient;
import net.minecraft.registry.Registries;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import org.mtr.catenarytool.MtrCatenaryTool;
import org.mtr.catenarytool.assets.AssetLibrary;
import org.mtr.catenarytool.compat.ModCompatibility;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.generation.SupportEnvironment;
import org.mtr.catenarytool.generation.SupportRules;
import org.mtr.catenarytool.generation.SupportSiteInspector;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 客户端编辑模式状态：草稿数据、选区、撤销/重做与草稿文件持久化。
 * 草稿只存在于客户端内存与配置目录，不会直接修改世界。
 */
public final class EditorState {

    public enum Tool {
        SELECT("select"),
        DRAG_CREATE("drag_create"),
        CURVE_EDIT("curve_edit"),
        SLOPE_EDIT("slope_edit"),
        SUPPORT_TUNE("support_tune"),
        CONNECTION_CHECK("connection_check");

        private final String key;

        Tool(String key) {
            this.key = key;
        }

        public String translationKey() {
            return "tool.mtr_catenary_tool." + key;
        }
    }

    public enum GeometryMode {
        STRAIGHT("straight"),
        ARC("arc"),
        FREEFORM("freeform"),
        SPIRAL("spiral");

        private final String key;

        GeometryMode(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public String translationKey() {
            return "geometry.mtr_catenary_tool." + key;
        }

        public static GeometryMode fromKey(String key) {
            if (key != null) {
                for (GeometryMode mode : values()) {
                    if (mode.key.equals(key)) {
                        return mode;
                    }
                }
            }
            return STRAIGHT;
        }
    }

    public static final int DRAFT_FILE_VERSION = 1;
    private static final String DRAFT_FILE_NAME = "mtr-catenary-tool-draft.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();

    private static boolean active = false;
    private static boolean mapPreview = false;
    private static Tool tool = Tool.SELECT;
    private static String statusMessage = "";
    private static GeometryMode geometryMode = GeometryMode.STRAIGHT;
    private static double geometryBulge = 3.0;
    private static boolean verticalCurve = false;
    private static boolean snapGrid = true;
    private static boolean snapNodes = true;
    private static boolean snapAnchors = true;
    private static boolean snapHeight = true;

    private static final DraftState draft = new DraftState();
    private static final Set<Long> selectedSegmentIds = new LinkedHashSet<>();
    private static final List<DraftState> undoStack = new ArrayList<>();
    private static final List<DraftState> redoStack = new ArrayList<>();
    private static final List<DraftSegment> clipboard = new ArrayList<>();
    private static boolean dirty = false;
    private static long revision = 0L;

    private EditorState() {
    }

    public static boolean isActive() {
        return active;
    }

    public static void setActive(boolean value) {
        active = value;
    }

    public static boolean toggle() {
        active = !active;
        return active;
    }

    public static boolean isMapPreview() {
        return mapPreview;
    }

    public static void setMapPreview(boolean value) {
        mapPreview = value;
    }

    public static boolean toggleMapPreview() {
        mapPreview = !mapPreview;
        return mapPreview;
    }

    public static Tool getTool() {
        return tool;
    }

    public static void setTool(Tool value) {
        tool = value;
    }

    public static Tool cycleTool() {
        Tool[] values = Tool.values();
        tool = values[(tool.ordinal() + 1) % values.length];
        return tool;
    }

    private static String tr(String key, Object... args) {
        return Text.translatable(key, args).getString();
    }

    public static GeometryMode getGeometryMode() {
        return geometryMode;
    }

    public static void setGeometryMode(GeometryMode value) {
        if (value != null) {
            geometryMode = value;
        }
    }

    /**
     * 切换当前几何模式；若有选中段则同步重算选中段。
     */
    public static GeometryMode cycleGeometryMode() {
        GeometryMode[] values = GeometryMode.values();
        geometryMode = values[(geometryMode.ordinal() + 1) % values.length];
        if (hasSelectedSegments()) {
            recordHistory();
            int changed = 0;
            for (DraftSegment segment : selectedMutableSegments()) {
                segment.geometryMode = geometryMode.key();
                if (geometryMode == GeometryMode.STRAIGHT) {
                    segment.curveBulge = 0.0;
                } else if (Math.abs(segment.curveBulge) < 1e-6) {
                    segment.curveBulge = geometryBulge;
                }
                if (segment.nodes.size() >= 2 && regenerateSegmentGeometry(segment, true)) {
                    changed++;
                }
            }
            if (changed > 0) {
                markDirty();
            }
        }
        return geometryMode;
    }

    public static double getGeometryBulge() {
        return geometryBulge;
    }

    public static void setGeometryBulge(double value) {
        if (Double.isFinite(value)) {
            geometryBulge = clamp(value, -64.0, 64.0);
        }
    }

    public static boolean isVerticalCurve() {
        return verticalCurve;
    }

    public static boolean toggleVerticalCurve() {
        verticalCurve = !verticalCurve;
        if (hasSelectedSegments()) {
            recordHistory();
            int changed = 0;
            for (DraftSegment segment : selectedMutableSegments()) {
                segment.verticalCurve = verticalCurve;
                if (regenerateSegmentGeometry(segment, true)) {
                    changed++;
                }
            }
            if (changed > 0) {
                markDirty();
            }
        }
        return verticalCurve;
    }

    public static boolean isSnapGrid() {
        return snapGrid;
    }

    public static boolean isSnapNodes() {
        return snapNodes;
    }

    public static boolean isSnapAnchors() {
        return snapAnchors;
    }

    public static boolean isSnapHeight() {
        return snapHeight;
    }

    public static boolean toggleSnapAll() {
        boolean next = !(snapGrid || snapNodes || snapAnchors || snapHeight);
        snapGrid = next;
        snapNodes = next;
        snapAnchors = next;
        snapHeight = next;
        return next;
    }

    public static String snapSummary() {
        List<String> parts = new ArrayList<>();
        if (snapGrid) {
            parts.add(tr("editor.mtr_catenary_tool.snap_grid"));
        }
        if (snapNodes) {
            parts.add(tr("editor.mtr_catenary_tool.snap_nodes"));
        }
        if (snapAnchors) {
            parts.add(tr("editor.mtr_catenary_tool.snap_anchors"));
        }
        if (snapHeight) {
            parts.add(tr("editor.mtr_catenary_tool.snap_height"));
        }
        return parts.isEmpty() ? tr("editor.mtr_catenary_tool.snap_off") : String.join("/", parts);
    }

    public static String getStatusMessage() {
        return statusMessage;
    }

    public static void setStatusMessage(String value) {
        statusMessage = value == null ? "" : value;
    }

    // ---------------------------------------------------------------------
    // 草稿查询
    // ---------------------------------------------------------------------

    /**
     * 返回当前草稿中所有轨道段的深拷贝，避免外部直接修改内部状态。
     */
    public static List<DraftSegment> getSegments() {
        List<DraftSegment> result = new ArrayList<>(draft.segments.size());
        for (DraftSegment segment : draft.segments) {
            result.add(segment.copy());
        }
        return result;
    }

    public static DraftSegment getSegment(long segmentId) {
        DraftSegment segment = mutableSegment(segmentId);
        return segment == null ? null : segment.copy();
    }

    public static int getSegmentCount() {
        return draft.segments.size();
    }

    public static int getNodeCount() {
        int count = 0;
        for (DraftSegment segment : draft.segments) {
            count += segment.nodes.size();
        }
        return count;
    }

    public static boolean isDirty() {
        return dirty;
    }

    public static long getRevision() {
        return revision;
    }

    private static void markDirty() {
        dirty = true;
        revision++;
    }

    public static int getUndoCount() {
        return undoStack.size();
    }

    public static int getRedoCount() {
        return redoStack.size();
    }

    public static boolean canUndo() {
        return !undoStack.isEmpty();
    }

    public static boolean canRedo() {
        return !redoStack.isEmpty();
    }

    public static boolean hasClipboard() {
        return !clipboard.isEmpty();
    }

    // ---------------------------------------------------------------------
    // 样式与吸附
    // ---------------------------------------------------------------------

    public static String getStyleId() {
        CatenaryConfig config = CatenaryConfig.get();
        String custom = config != null && config.profile != null ? config.profile.styleId : null;
        if (custom != null && !custom.isEmpty()) {
            AssetLibrary library = AssetLibrary.get();
            AssetLibrary.StyleDefinition style = library.findStyleByKey(custom);
            if (style != null && style.enabled && library.isGroupEnabled(style.groupId)) {
                return custom;
            }
        }
        String template = config != null && config.profile != null ? config.profile.template : null;
        return template != null && CatenaryConfig.TEMPLATE_IDS.contains(template)
                ? template : CatenaryConfig.TEMPLATE_IDS.get(0);
    }

    public static boolean isStyleAvailable(String styleId) {
        if (styleId == null) {
            return false;
        }
        if (CatenaryConfig.TEMPLATE_IDS.contains(styleId)) {
            return true;
        }
        AssetLibrary library = AssetLibrary.get();
        AssetLibrary.StyleDefinition style = library.findStyleByKey(styleId);
        return style != null && style.enabled && library.isGroupEnabled(style.groupId);
    }

    public static String styleTemplateOf(String styleId) {
        if (styleId != null && styleId.startsWith("style_")) {
            AssetLibrary.StyleDefinition style = AssetLibrary.get().findStyleByKey(styleId);
            if (style != null) {
                return style.template;
            }
        }
        return styleId != null && CatenaryConfig.TEMPLATE_IDS.contains(styleId)
                ? styleId : CatenaryConfig.TEMPLATE_IDS.get(0);
    }

    public static List<CatenaryConfig.MsdPart> styleParts(String styleId) {
        if (styleId != null && styleId.startsWith("style_")) {
            AssetLibrary.StyleDefinition style = AssetLibrary.get().findStyleByKey(styleId);
            if (style != null) {
                return AssetLibrary.get().resolveParts(style);
            }
        }
        CatenaryConfig config = CatenaryConfig.get();
        if (config != null && config.msdMapping != null && config.msdMapping.parts != null) {
            return AssetLibrary.copyParts(config.msdMapping.parts);
        }
        return AssetLibrary.defaultParts();
    }

    /**
     * 切换编辑器内样式；仅重算当前选区/草稿的校验结果，不触碰世界。
     */
    public static boolean setStyleId(String styleId) {
        if (styleId == null) {
            return false;
        }
        CatenaryConfig config = CatenaryConfig.get();
        if (CatenaryConfig.TEMPLATE_IDS.contains(styleId)) {
            if (styleId.equals(getStyleId())
                    && (config.profile.styleId == null || config.profile.styleId.isEmpty())) {
                return false;
            }
            config.profile.template = styleId;
            config.profile.styleId = "";
            config.save();
            return true;
        }
        if (!isStyleAvailable(styleId)) {
            return false;
        }
        if (styleId.equals(getStyleId())) {
            return false;
        }
        AssetLibrary.StyleDefinition style = AssetLibrary.get().findStyleByKey(styleId);
        if (style == null) {
            return false;
        }
        config.profile.styleId = styleId;
        config.profile.template = style.template;
        config.save();
        return true;
    }

    public static String cycleStyleId() {
        List<String> styles = AssetLibrary.get().enabledStyleIds();
        int index = styles.indexOf(getStyleId());
        String next = styles.get((index + 1) % styles.size());
        setStyleId(next);
        return next;
    }

    public static String styleName(String styleId) {
        if (styleId != null && styleId.startsWith("style_")) {
            AssetLibrary.StyleDefinition style = AssetLibrary.get().findStyleByKey(styleId);
            if (style != null) {
                return style.name == null || style.name.isEmpty()
                        ? Text.translatable("assets.mtr_catenary_tool.unnamed_style").getString()
                        : style.name;
            }
        }
        return Text.translatable("template.mtr_catenary_tool." + styleTemplateOf(styleId)).getString();
    }

    public static List<String> requiredPartsForStyle(String styleId) {
        String template = styleTemplateOf(styleId);
        if ("double_track_double_arm".equals(template)) {
            return List.of("pole", "double_arm", "node");
        }
        if ("gantry".equals(template)) {
            return List.of("pole", "gantry", "node");
        }
        return List.of("pole", "single_arm", "node");
    }

    public static boolean isStyleCalibrated(String styleId) {
        if (styleId != null && styleId.startsWith("style_")) {
            AssetLibrary.StyleDefinition style = AssetLibrary.get().findStyleByKey(styleId);
            if (style == null || !style.calibrated) {
                return false;
            }
            List<CatenaryConfig.MsdPart> parts = styleParts(styleId);
            for (String partId : requiredPartsForStyle(styleId)) {
                CatenaryConfig.MsdPart match = AssetLibrary.findPart(parts, partId);
                if (match == null || match.blockIds == null || match.blockIds.isEmpty()) {
                    return false;
                }
            }
            return true;
        }
        CatenaryConfig config = CatenaryConfig.get();
        if (config == null || config.msdMapping == null || config.msdMapping.parts == null) {
            return false;
        }
        for (String partId : requiredPartsForStyle(styleId)) {
            CatenaryConfig.MsdPart match = findPart(config, partId);
            if (match == null || !match.calibrated || match.blockIds == null || match.blockIds.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    public static boolean isCurrentStyleCalibrated() {
        return isStyleCalibrated(getStyleId());
    }

    public static double snapYaw(double yaw) {
        CatenaryConfig config = CatenaryConfig.get();
        int step = config != null && config.profile != null ? config.profile.snapAngle : 0;
        if (step <= 0) {
            return normalizeYaw(yaw);
        }
        double snapped = Math.round(yaw / step) * (double) step;
        return normalizeYaw(snapped);
    }

    public static String snapAngleLabel() {
        CatenaryConfig config = CatenaryConfig.get();
        int step = config != null && config.profile != null ? config.profile.snapAngle : 0;
        return step <= 0 ? "-" : step + "°";
    }

    // ---------------------------------------------------------------------
    // 轨道中心线采样
    // ---------------------------------------------------------------------

    /**
     * 中心线采样点：包含按采样间隔生成的点与原始节点关键点。
     */
    public static final class Sample {
        public final long segmentId;
        public final double s;
        public final double x;
        public final double y;
        public final double z;
        public final double tangentX;
        public final double tangentZ;
        public final double normalX;
        public final double normalZ;
        public final double slopePercent;
        public final double curvatureRadius;
        public final double yaw;
        public final boolean keyPoint;

        Sample(long segmentId, double s, double x, double y, double z, double tangentX, double tangentZ,
               double slopePercent, double curvatureRadius, double yaw, boolean keyPoint) {
            this.segmentId = segmentId;
            this.s = s;
            this.x = x;
            this.y = y;
            this.z = z;
            double len = Math.hypot(tangentX, tangentZ);
            if (len < 1e-9) {
                tangentX = 1.0;
                tangentZ = 0.0;
                len = 1.0;
            }
            this.tangentX = tangentX / len;
            this.tangentZ = tangentZ / len;
            this.normalX = -this.tangentZ;
            this.normalZ = this.tangentX;
            this.slopePercent = slopePercent;
            this.curvatureRadius = curvatureRadius;
            this.yaw = yaw;
            this.keyPoint = keyPoint;
        }

        public String tangentLabel() {
            return String.format(Locale.ROOT, "%.1f°", Math.toDegrees(Math.atan2(tangentX, tangentZ)));
        }

        public String normalLabel() {
            return String.format(Locale.ROOT, "%.1f°", Math.toDegrees(Math.atan2(normalX, normalZ)));
        }

        public String radiusLabel() {
            return Double.isFinite(curvatureRadius)
                    ? String.format(Locale.ROOT, "%.1f", curvatureRadius) : "-";
        }

        public String slopeLabel() {
            return String.format(Locale.ROOT, "%.2f%%", slopePercent);
        }

        public String yawLabel() {
            return String.format(Locale.ROOT, "%.1f°", yaw);
        }
    }

    private static final class PolylinePoint {
        double x;
        double y;
        double z;
        double tangentX = 1.0;
        double tangentZ;
        double slopePercent;
    }

    private static double polylineLength(List<DraftNode> nodes) {
        double total = 0.0;
        for (int i = 1; i < nodes.size(); i++) {
            DraftNode a = nodes.get(i - 1);
            DraftNode b = nodes.get(i);
            total += Math.hypot(b.x - a.x, b.z - a.z);
        }
        return total;
    }

    private static PolylinePoint pointAtDistance(List<DraftNode> nodes, double distance) {
        PolylinePoint point = new PolylinePoint();
        if (nodes == null || nodes.isEmpty()) {
            return point;
        }
        if (nodes.size() == 1) {
            DraftNode node = nodes.get(0);
            point.x = node.x;
            point.y = node.y;
            point.z = node.z;
            return point;
        }
        double remaining = Math.max(0.0, distance);
        for (int i = 1; i < nodes.size(); i++) {
            DraftNode a = nodes.get(i - 1);
            DraftNode b = nodes.get(i);
            double dx = b.x - a.x;
            double dy = b.y - a.y;
            double dz = b.z - a.z;
            double len = Math.hypot(dx, dz);
            if (len < 1e-9) {
                continue;
            }
            if (remaining <= len || i == nodes.size() - 1) {
                double t = Math.max(0.0, Math.min(1.0, remaining / len));
                point.x = a.x + dx * t;
                point.y = a.y + dy * t;
                point.z = a.z + dz * t;
                point.tangentX = dx / len;
                point.tangentZ = dz / len;
                point.slopePercent = Math.abs(dy) / len * 100.0;
                return point;
            }
            remaining -= len;
        }
        DraftNode last = nodes.get(nodes.size() - 1);
        point.x = last.x;
        point.y = last.y;
        point.z = last.z;
        return point;
    }

    private static double curvatureRadiusAt(List<DraftNode> nodes, double total, double s) {
        if (nodes == null || nodes.size() < 3 || total <= 1e-6) {
            return Double.POSITIVE_INFINITY;
        }
        double d = Math.min(1.5, total / 3.0);
        if (d < 1e-3) {
            return Double.POSITIVE_INFINITY;
        }
        double s0 = Math.max(0.0, s - d);
        double s2 = Math.min(total, s + d);
        if (s2 - s0 < 1e-3) {
            return Double.POSITIVE_INFINITY;
        }
        PolylinePoint p0 = pointAtDistance(nodes, s0);
        PolylinePoint p1 = pointAtDistance(nodes, s);
        PolylinePoint p2 = pointAtDistance(nodes, s2);
        double abx = p1.x - p0.x;
        double abz = p1.z - p0.z;
        double bcx = p2.x - p1.x;
        double bcz = p2.z - p1.z;
        double acx = p2.x - p0.x;
        double acz = p2.z - p0.z;
        double ab = Math.hypot(abx, abz);
        double bc = Math.hypot(bcx, bcz);
        double ac = Math.hypot(acx, acz);
        double cross = Math.abs(abx * bcz - abz * bcx);
        if (ab < 1e-6 || bc < 1e-6 || ac < 1e-6 || cross < 1e-6) {
            return Double.POSITIVE_INFINITY;
        }
        double radius = ab * bc * ac / (2.0 * cross);
        return Double.isFinite(radius) ? radius : Double.POSITIVE_INFINITY;
    }

    public static List<Sample> sampleSegment(DraftSegment segment) {
        List<Sample> result = new ArrayList<>();
        if (segment == null || segment.nodes == null || segment.nodes.isEmpty()) {
            return result;
        }
        List<DraftNode> nodes = segment.nodes;
        if (nodes.size() == 1) {
            DraftNode node = nodes.get(0);
            result.add(new Sample(segment.id, 0.0, node.x, node.y, node.z, 1.0, 0.0,
                    0.0, Double.POSITIVE_INFINITY, node.yaw, true));
            return result;
        }
        double spacing = clamp(CatenaryConfig.get().sampling.spacing, 0.5, 5.0);
        double total = polylineLength(nodes);
        if (total <= 1e-6) {
            DraftNode node = nodes.get(0);
            result.add(new Sample(segment.id, 0.0, node.x, node.y, node.z, 1.0, 0.0,
                    0.0, Double.POSITIVE_INFINITY, node.yaw, true));
            return result;
        }
        List<Double> positions = new ArrayList<>();
        int steps = Math.max(1, (int) Math.ceil(total / spacing));
        for (int i = 0; i <= steps; i++) {
            positions.add(Math.min(total, i * spacing));
        }
        List<Double> keyPositions = new ArrayList<>();
        keyPositions.add(0.0);
        double cumulative = 0.0;
        for (int i = 1; i < nodes.size(); i++) {
            DraftNode a = nodes.get(i - 1);
            DraftNode b = nodes.get(i);
            cumulative += Math.hypot(b.x - a.x, b.z - a.z);
            keyPositions.add(Math.min(total, cumulative));
        }
        for (double key : keyPositions) {
            boolean covered = false;
            for (double existing : positions) {
                if (Math.abs(existing - key) < 0.05) {
                    covered = true;
                    break;
                }
            }
            if (!covered) {
                positions.add(key);
            }
        }
        positions.sort(Double::compare);
        List<Double> unique = new ArrayList<>();
        for (double position : positions) {
            if (unique.isEmpty() || position - unique.get(unique.size() - 1) > 1e-3) {
                unique.add(position);
            }
        }
        if (!unique.isEmpty() && unique.get(unique.size() - 1) < total - 1e-6) {
            unique.add(total);
        }
        for (double s : unique) {
            PolylinePoint point = pointAtDistance(nodes, s);
            boolean keyPoint = false;
            for (double key : keyPositions) {
                if (Math.abs(key - s) <= 0.06) {
                    keyPoint = true;
                    break;
                }
            }
            double radius = curvatureRadiusAt(nodes, total, s);
            double yaw = Math.toDegrees(Math.atan2(point.tangentX, point.tangentZ));
            result.add(new Sample(segment.id, s, point.x, point.y, point.z, point.tangentX, point.tangentZ,
                    point.slopePercent, radius, normalizeYaw(yaw), keyPoint));
        }
        return result;
    }

    public static List<Sample> sampleSegments(List<DraftSegment> segments) {
        List<Sample> result = new ArrayList<>();
        if (segments == null) {
            return result;
        }
        for (DraftSegment segment : segments) {
            result.addAll(sampleSegment(segment));
        }
        return result;
    }

    public static List<Sample> sampleDraft() {
        return sampleSegments(draft.segments);
    }

    public static Sample nearestSample(double worldX, double worldZ, double maxDistance) {
        Sample best = null;
        double bestDistance = maxDistance;
        for (Sample sample : sampleDraft()) {
            double distance = Math.hypot(sample.x - worldX, sample.z - worldZ);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = sample;
            }
        }
        return best;
    }

    // ---------------------------------------------------------------------
    // 支撑布局
    // ---------------------------------------------------------------------

    public static final class Support {
        public final long segmentId;
        public final int index;
        public final double s;
        public final double centerX;
        public final double centerY;
        public final double centerZ;
        public final double poleX;
        public final double poleZ;
        public final double anchorX;
        public final double anchorY;
        public final double anchorZ;
        public final double yaw;
        public final double stagger;
        public final double height;
        public final double curvatureRadius;
        public final double spacing;
        public final String kind;
        public final boolean locked;
        public final SupportEnvironment environment;
        public final boolean poleRequired;
        public final boolean avoided;
        public final boolean platformNear;
        public final boolean turnoutNear;

        Support(long segmentId, int index, double s, double centerX, double centerY, double centerZ,
                double poleX, double poleZ, double anchorX, double anchorY, double anchorZ,
                double yaw, double stagger, double height, double curvatureRadius, double spacing,
                String kind, boolean locked, SupportEnvironment environment, boolean poleRequired,
                boolean avoided, boolean platformNear, boolean turnoutNear) {
            this.segmentId = segmentId;
            this.index = index;
            this.s = s;
            this.centerX = centerX;
            this.centerY = centerY;
            this.centerZ = centerZ;
            this.poleX = poleX;
            this.poleZ = poleZ;
            this.anchorX = anchorX;
            this.anchorY = anchorY;
            this.anchorZ = anchorZ;
            this.yaw = yaw;
            this.stagger = stagger;
            this.height = height;
            this.curvatureRadius = curvatureRadius;
            this.spacing = spacing;
            this.kind = kind;
            this.locked = locked;
            this.environment = environment;
            this.poleRequired = poleRequired;
            this.avoided = avoided;
            this.platformNear = platformNear;
            this.turnoutNear = turnoutNear;
        }

        public String kindKey() {
            return "settings.mtr_catenary_tool.mapping.part." + kind;
        }

        public String yawLabel() {
            return String.format(Locale.ROOT, "%.1f°", yaw);
        }

        public String heightLabel() {
            return String.format(Locale.ROOT, "%.2f", height);
        }

        public String staggerLabel() {
            return String.format(Locale.ROOT, "%.2f", stagger);
        }

        public String spacingLabel() {
            return String.format(Locale.ROOT, "%.1f", spacing);
        }
    }

    private static CatenaryConfig.MsdPart findPart(CatenaryConfig config, String partId) {
        if (config == null || config.msdMapping == null || config.msdMapping.parts == null) {
            return null;
        }
        for (CatenaryConfig.MsdPart part : config.msdMapping.parts) {
            if (part != null && partId.equals(part.id)) {
                return part;
            }
        }
        return null;
    }

    private static CatenaryConfig.MsdPart findPartForStyle(CatenaryConfig config, String styleId, String partId) {
        if (styleId != null && styleId.startsWith("style_")) {
            return AssetLibrary.findPart(styleParts(styleId), partId);
        }
        return findPart(config, partId);
    }

    private static String segmentStyleId(DraftSegment segment) {
        String style = segment == null ? null
                : (segment.styleId != null && !segment.styleId.isEmpty() ? segment.styleId : segment.preset);
        if (style == null || !isStyleAvailable(style)) {
            return getStyleId();
        }
        return style;
    }

    public static DraftSupportOverride findOverride(DraftSegment segment, int index) {
        if (segment == null || segment.supportOverrides == null) {
            return null;
        }
        for (DraftSupportOverride override : segment.supportOverrides) {
            if (override != null && override.index == index) {
                return override;
            }
        }
        return null;
    }

    public static List<Support> layoutSupports(DraftSegment segment) {
        List<Support> result = new ArrayList<>();
        if (segment == null || segment.nodes == null || segment.nodes.size() < 2) {
            return result;
        }
        CatenaryConfig config = CatenaryConfig.get();
        CatenaryConfig.Profile profile = config.profile;
        List<DraftNode> nodes = segment.nodes;
        double total = polylineLength(nodes);
        if (total <= 1e-6) {
            return result;
        }
        String style = segmentStyleId(segment);
        String templateStyle = styleTemplateOf(style);
        String kind = SupportRules.styleKind(templateStyle);
        List<CatenaryConfig.MsdPart> stylePartList = styleParts(style);
        double staggerMagnitude = profile.stagger;
        double poleOffset = profile.poleOffset;
        double heightMin = Double.NEGATIVE_INFINITY;
        double heightMax = Double.POSITIVE_INFINITY;
        CatenaryConfig.MsdPart armPart = AssetLibrary.findPart(stylePartList, kind);
        if (armPart != null) {
            double minHeight = Math.min(armPart.minHeight, armPart.maxHeight);
            double maxHeight = Math.max(armPart.minHeight, armPart.maxHeight);
            heightMin = Math.max(heightMin, minHeight);
            heightMax = Math.min(heightMax, maxHeight);
            double minSide = Math.min(armPart.minSideOffset, armPart.maxSideOffset);
            double maxSide = Math.max(armPart.minSideOffset, armPart.maxSideOffset);
            staggerMagnitude = maxSide <= 0.0 ? 0.0 : clamp(staggerMagnitude, Math.max(0.0, minSide), maxSide);
        }
        CatenaryConfig.MsdPart polePart = AssetLibrary.findPart(stylePartList, "pole");
        if (polePart != null) {
            double minHeight = Math.min(polePart.minHeight, polePart.maxHeight);
            double maxHeight = Math.max(polePart.minHeight, polePart.maxHeight);
            heightMin = Math.max(heightMin, minHeight);
            heightMax = Math.min(heightMax, maxHeight);
            double minSide = Math.min(polePart.minSideOffset, polePart.maxSideOffset);
            double maxSide = Math.max(polePart.minSideOffset, polePart.maxSideOffset);
            poleOffset = clamp(poleOffset, minSide, maxSide);
        }
        if (heightMin > heightMax) {
            double lo = Double.POSITIVE_INFINITY;
            double hi = Double.NEGATIVE_INFINITY;
            if (armPart != null) {
                lo = Math.min(lo, Math.min(armPart.minHeight, armPart.maxHeight));
                hi = Math.max(hi, Math.max(armPart.minHeight, armPart.maxHeight));
            }
            if (polePart != null) {
                lo = Math.min(lo, Math.min(polePart.minHeight, polePart.maxHeight));
                hi = Math.max(hi, Math.max(polePart.minHeight, polePart.maxHeight));
            }
            heightMin = lo;
            heightMax = hi;
        }
        double height = clamp(profile.supportHeight, heightMin, heightMax);
        double baseSpacing = clamp(profile.mastSpacing, 8.0, 96.0);
        List<Double> positions = new ArrayList<>();
        double s = 0.0;
        int guard = 0;
        while (s <= total + 1e-6 && guard++ < 1024) {
            positions.add(Math.min(s, total));
            if (s >= total - 1e-6) {
                break;
            }
            double step = baseSpacing;
            if (profile.curveAutoDensify) {
                double radius = curvatureRadiusAt(nodes, total, s);
                if (Double.isFinite(radius) && radius > 1e-3) {
                    step = baseSpacing * clamp(radius / Math.max(1.0, profile.curveMinRadius), 0.5, 1.0);
                }
            }
            s += Math.max(5.0, step);
        }
        if (!positions.isEmpty()) {
            double last = positions.get(positions.size() - 1);
            if (last < total - 1e-6) {
                if (total - last > baseSpacing * 0.25) {
                    positions.add(total);
                } else {
                    positions.set(positions.size() - 1, total);
                }
            }
        }
        for (int i = 0; i < positions.size(); i++) {
            double at = positions.get(i);
            PolylinePoint point = pointAtDistance(nodes, at);
            double yaw = snapYaw(Math.toDegrees(Math.atan2(point.tangentX, point.tangentZ)));
            double stagger = staggerMagnitude * (i % 2 == 0 ? 1.0 : -1.0);
            double radius = curvatureRadiusAt(nodes, total, at);
            double nx = -point.tangentZ;
            double nz = point.tangentX;
            double centerX = point.x;
            double centerY = point.y;
            double centerZ = point.z;
            double poleX = centerX + nx * poleOffset;
            double poleZ = centerZ + nz * poleOffset;
            double anchorX = centerX + nx * stagger;
            double anchorY = centerY + height;
            double anchorZ = centerZ + nz * stagger;
            double spacingToPrev = i == 0 ? at : at - positions.get(i - 1);
            DraftSupportOverride override = findOverride(segment, i);
            boolean locked = override != null && override.locked;
            if (override != null) {
                centerX += override.offsetX;
                centerY += override.offsetY;
                centerZ += override.offsetZ;
                poleX += override.offsetX;
                poleZ += override.offsetZ;
                anchorX += override.offsetX;
                anchorY += override.offsetY;
                anchorZ += override.offsetZ;
                yaw = normalizeYaw(yaw + override.yawOffset);
            }
            MinecraftClient client = MinecraftClient.getInstance();
            SupportSiteInspector.Site site = SupportSiteInspector.inspect(
                    client == null ? null : client.world, centerX, centerY, centerZ,
                    poleX, poleZ, height, point.tangentX, point.tangentZ);
            SupportEnvironment environment = site.environment;
            String effectiveKind = SupportRules.resolveKind(kind, segment.forcedForm,
                    environment, site.platformNear);
            boolean poleRequired = SupportRules.poleRequired(environment);
            boolean avoided = site.turnoutNear;
            result.add(new Support(segment.id, i, at, centerX, centerY, centerZ, poleX, poleZ,
                    anchorX, anchorY, anchorZ, yaw, stagger, height, radius, spacingToPrev,
                    effectiveKind, locked, environment, poleRequired, avoided,
                    site.platformNear, site.turnoutNear));
        }
        return result;
    }

    public static List<Support> layoutAllSupports() {
        List<Support> result = new ArrayList<>();
        for (DraftSegment segment : draft.segments) {
            result.addAll(layoutSupports(segment));
        }
        return result;
    }

    public static int supportCount() {
        int count = 0;
        for (DraftSegment segment : draft.segments) {
            count += layoutSupports(segment).size();
        }
        return count;
    }

    public static Support nearestSupport(double worldX, double worldZ, double maxDistance) {
        Support best = null;
        double bestDistance = maxDistance;
        for (Support support : layoutAllSupports()) {
            double anchorDist = Math.hypot(support.anchorX - worldX, support.anchorZ - worldZ);
            double poleDist = support.poleRequired
                    ? Math.hypot(support.poleX - worldX, support.poleZ - worldZ)
                    : Double.MAX_VALUE;
            double distance = Math.min(anchorDist, poleDist);
            if (distance <= bestDistance) {
                bestDistance = distance;
                best = support;
            }
        }
        return best;
    }

    public static boolean toggleSupportLock(long segmentId, int index) {
        if (index < 0) {
            return false;
        }
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || index >= layoutSupports(segment).size()) {
            return false;
        }
        recordHistory();
        if (segment.supportOverrides == null) {
            segment.supportOverrides = new ArrayList<>();
        }
        DraftSupportOverride existing = null;
        for (DraftSupportOverride override : segment.supportOverrides) {
            if (override != null && override.index == index) {
                existing = override;
                break;
            }
        }
        if (existing != null && existing.locked) {
            existing.locked = false;
        } else {
            if (existing == null) {
                existing = new DraftSupportOverride();
                existing.index = index;
                segment.supportOverrides.add(existing);
            }
            existing.locked = true;
        }
        markDirty();
        return true;
    }

    public static boolean setSupportOverride(long segmentId, int index, double offsetX, double offsetY,
                                             double offsetZ, double yawOffset, boolean locked) {
        if (!isFinite(offsetX, offsetY, offsetZ, yawOffset) || !canOverrideSupport(segmentId, index)) {
            return false;
        }
        recordHistory();
        return applySupportOverride(segmentId, index, offsetX, offsetY, offsetZ, yawOffset, locked);
    }

    public static boolean setSupportOverrideSilent(long segmentId, int index, double offsetX, double offsetY,
                                                   double offsetZ, double yawOffset, boolean locked) {
        if (!isFinite(offsetX, offsetY, offsetZ, yawOffset) || !canOverrideSupport(segmentId, index)) {
            return false;
        }
        return applySupportOverride(segmentId, index, offsetX, offsetY, offsetZ, yawOffset, locked);
    }

    private static boolean canOverrideSupport(long segmentId, int index) {
        DraftSegment segment = getSegment(segmentId);
        return segment != null && index >= 0 && index < layoutSupports(segment).size();
    }

    private static boolean applySupportOverride(long segmentId, int index, double offsetX, double offsetY,
                                                double offsetZ, double yawOffset, boolean locked) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return false;
        }
        if (segment.supportOverrides == null) {
            segment.supportOverrides = new ArrayList<>();
        }
        DraftSupportOverride existing = null;
        for (DraftSupportOverride override : segment.supportOverrides) {
            if (override != null && override.index == index) {
                existing = override;
                break;
            }
        }
        if (existing == null) {
            existing = new DraftSupportOverride();
            existing.index = index;
            segment.supportOverrides.add(existing);
        }
        existing.offsetX = offsetX;
        existing.offsetY = offsetY;
        existing.offsetZ = offsetZ;
        existing.yawOffset = normalizeYaw(yawOffset);
        existing.locked = locked;
        markDirty();
        return true;
    }

    // ---------------------------------------------------------------------
    // 模板段与节点快捷编辑
    // ---------------------------------------------------------------------

    /**
     * 按当前样式生成一段位于世界坐标 (x,y,z) 的轨道草稿，仅写入草稿。
     */
    public static long createTemplateSegment(double x, double y, double z) {
        if (!isFinite(x, y, z)) {
            return -1L;
        }
        CatenaryConfig config = CatenaryConfig.get();
        double spacing = Math.max(1.0, Math.min(config.sampling.spacing, config.sampling.maxInterval));
        double span = Math.max(spacing * 2.0, config.profile.mastSpacing);
        String style = getStyleId();
        if ("double_track_double_arm".equals(style)) {
            long first = addTemplateLine(x, y, z, 0.0, span, spacing, style);
            addTemplateLine(x, y, z, 2.0, span, spacing, style);
            return first;
        }
        return addTemplateLine(x, y, z, 0.0, span, spacing, style);
    }

    private static long addTemplateLine(double x, double y, double z, double lateralOffset,
                                        double span, double spacing, String style) {
        int steps = Math.max(1, (int) Math.ceil(span / spacing));
        double startX = x - span / 2.0;
        double startZ = z + lateralOffset;
        recordHistory();
        DraftSegment segment = new DraftSegment();
        segment.id = draft.nextId++;
        segment.name = style + "#" + segment.id;
        segment.styleId = style;
        segment.preset = style;
        segment.group = "";
        segment.color = colorForPreset(style);
        for (int i = 0; i <= steps; i++) {
            double t = (double) i / steps;
            DraftNode node = new DraftNode();
            node.id = draft.nextId++;
            node.x = startX + span * t;
            node.y = y;
            node.z = startZ;
            node.yaw = 0.0;
            node.pitch = 0.0;
            segment.nodes.add(node);
        }
        draft.segments.add(segment);
        selectedSegmentIds.clear();
        selectedSegmentIds.add(segment.id);
        markDirty();
        return segment.id;
    }

    /**
     * 在选中段末尾按当前朝向追加一个节点；无选中段时新建模板段。
     */
    public static long appendPointToSelection(double x, double y, double z) {
        if (!isFinite(x, y, z)) {
            return -1L;
        }
        List<DraftSegment> selected = selectedMutableSegments();
        if (selected.isEmpty()) {
            return createTemplateSegment(x, y, z);
        }
        DraftSegment segment = selected.get(0);
        double yaw = 0.0;
        double px = x;
        double py = y;
        double pz = z;
        if (!segment.nodes.isEmpty()) {
            DraftNode last = segment.nodes.get(segment.nodes.size() - 1);
            yaw = snapYaw(last.yaw);
            double step = Math.max(1.0, CatenaryConfig.get().sampling.spacing);
            px = last.x + Math.sin(Math.toRadians(yaw)) * step;
            pz = last.z + Math.cos(Math.toRadians(yaw)) * step;
            py = last.y;
        }
        if (Math.abs(x) > 1e-9 || Math.abs(z) > 1e-9) {
            px = x;
            pz = z;
            py = y;
            if (!segment.nodes.isEmpty()) {
                DraftNode last = segment.nodes.get(segment.nodes.size() - 1);
                yaw = snapYaw(Math.toDegrees(Math.atan2(px - last.x, pz - last.z)));
            }
        }
        return addNode(segment.id, px, py, pz, yaw, 0.0);
    }

    public static boolean snapSelectedYaw() {
        List<DraftSegment> selected = selectedMutableSegments();
        if (selected.isEmpty()) {
            return false;
        }
        recordHistory();
        for (DraftSegment segment : selected) {
            for (DraftNode node : segment.nodes) {
                node.yaw = snapYaw(node.yaw);
            }
        }
        markDirty();
        return true;
    }

    // ---------------------------------------------------------------------
    // 高级几何模式（直线/圆弧/自由曲线/缓和曲线）
    // ---------------------------------------------------------------------

    private static final class PathPoint {
        final double x;
        final double y;
        final double z;
        double yaw;

        PathPoint(double x, double y, double z, double yaw) {
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
        }
    }

    private static double smoothstep(double t) {
        return t * t * (3.0 - 2.0 * t);
    }

    private static double smootherstep(double t) {
        return t * t * t * (t * (t * 6.0 - 15.0) + 10.0);
    }

    private static List<PathPoint> buildGeometryPoints(double x1, double y1, double z1,
                                                      double x2, double y2, double z2,
                                                      GeometryMode mode, double bulge,
                                                      boolean verticalCurve, CatenaryConfig config) {
        List<PathPoint> result = new ArrayList<>();
        double chord = Math.hypot(x2 - x1, z2 - z1);
        if (!Double.isFinite(chord) || chord < 1e-4) {
            result.add(new PathPoint(x1, y1, z1, 0.0));
            return result;
        }
        CatenaryConfig cfg = config == null ? CatenaryConfig.get() : config;
        double spacing = clamp(cfg.sampling.spacing, 0.5, Math.max(0.5, cfg.sampling.maxInterval * 0.9));
        double effectiveBulge = mode == GeometryMode.STRAIGHT || !Double.isFinite(bulge) ? 0.0 : bulge;
        if (mode == GeometryMode.ARC) {
            effectiveBulge = clamp(effectiveBulge, -chord / 2.0, chord / 2.0);
        }
        double ux = (x2 - x1) / chord;
        double uz = (z2 - z1) / chord;
        double nx = -uz;
        double nz = ux;
        double qx = (x1 + x2) / 2.0 + nx * 2.0 * effectiveBulge;
        double qz = (z1 + z2) / 2.0 + nz * 2.0 * effectiveBulge;
        boolean arc = mode == GeometryMode.ARC && Math.abs(effectiveBulge) > 1e-4;
        double arcCx = 0.0;
        double arcCz = 0.0;
        double arcRadius = 0.0;
        double arcStartAngle = 0.0;
        double arcDelta = 0.0;
        if (arc) {
            double midX = (x1 + x2) / 2.0;
            double midZ = (z1 + z2) / 2.0;
            double h = (effectiveBulge * effectiveBulge - chord * chord / 4.0) / (2.0 * effectiveBulge);
            arcCx = midX + nx * h;
            arcCz = midZ + nz * h;
            arcRadius = Math.hypot(chord / 2.0, h);
            double a0 = Math.atan2(z1 - arcCz, x1 - arcCx);
            double a1 = Math.atan2(z2 - arcCz, x2 - arcCx);
            double delta = a1 - a0;
            while (delta > Math.PI) {
                delta -= Math.PI * 2.0;
            }
            while (delta <= -Math.PI) {
                delta += Math.PI * 2.0;
            }
            arcStartAngle = a0;
            arcDelta = delta;
        }
        int dense = 256;
        double[] px = new double[dense + 1];
        double[] pz = new double[dense + 1];
        double[] pt = new double[dense + 1];
        for (int i = 0; i <= dense; i++) {
            double t = (double) i / dense;
            double x;
            double z;
            switch (mode) {
                case ARC -> {
                    if (arc) {
                        double angle = arcStartAngle + arcDelta * t;
                        x = arcCx + arcRadius * Math.cos(angle);
                        z = arcCz + arcRadius * Math.sin(angle);
                    } else {
                        x = x1 + (x2 - x1) * t;
                        z = z1 + (z2 - z1) * t;
                    }
                }
                case FREEFORM -> {
                    double m = 1.0 - t;
                    x = m * m * x1 + 2.0 * m * t * qx + t * t * x2;
                    z = m * m * z1 + 2.0 * m * t * qz + t * t * z2;
                }
                case SPIRAL -> {
                    double eased = smootherstep(t);
                    x = x1 + (x2 - x1) * t + nx * effectiveBulge * eased;
                    z = z1 + (z2 - z1) * t + nz * effectiveBulge * eased;
                }
                default -> {
                    x = x1 + (x2 - x1) * t;
                    z = z1 + (z2 - z1) * t;
                }
            }
            px[i] = x;
            pz[i] = z;
            pt[i] = t;
        }
        double[] cumulative = new double[dense + 1];
        for (int i = 1; i <= dense; i++) {
            cumulative[i] = cumulative[i - 1] + Math.hypot(px[i] - px[i - 1], pz[i] - pz[i - 1]);
        }
        double total = cumulative[dense];
        if (total < 1e-6) {
            result.add(new PathPoint(x1, y1, z1, 0.0));
            return result;
        }
        int steps = Math.max(1, (int) Math.ceil(total / spacing));
        for (int i = 0; i <= steps; i++) {
            double target = total * i / steps;
            int idx = 0;
            while (idx < dense - 1 && cumulative[idx + 1] < target) {
                idx++;
            }
            double segLength = cumulative[idx + 1] - cumulative[idx];
            double fraction = segLength < 1e-9 ? 0.0 : (target - cumulative[idx]) / segLength;
            double x = px[idx] + (px[idx + 1] - px[idx]) * fraction;
            double z = pz[idx] + (pz[idx + 1] - pz[idx]) * fraction;
            double t = pt[idx] + (pt[idx + 1] - pt[idx]) * fraction;
            double y = y1 + (y2 - y1) * (verticalCurve ? smoothstep(t) : t);
            result.add(new PathPoint(x, y, z, 0.0));
        }
        for (int i = 0; i < result.size(); i++) {
            PathPoint a = result.get(Math.max(0, i - 1));
            PathPoint b = result.get(Math.min(result.size() - 1, i + 1));
            double yaw = Math.toDegrees(Math.atan2(b.x - a.x, b.z - a.z));
            result.get(i).yaw = snapYaw(Double.isNaN(yaw) ? 0.0 : yaw);
        }
        return result;
    }

    /**
     * 生成当前几何参数下的预览路径（仅用于俯视编辑器绘制预览）。
     */
    public static List<double[]> previewGeometry(double x1, double y1, double z1,
                                                 double x2, double y2, double z2) {
        List<PathPoint> points = buildGeometryPoints(x1, y1, z1, x2, y2, z2, geometryMode, geometryBulge,
                verticalCurve, CatenaryConfig.get());
        List<double[]> result = new ArrayList<>(points.size());
        for (PathPoint point : points) {
            result.add(new double[]{point.x, point.y, point.z});
        }
        return result;
    }

    private static boolean regenerateSegmentGeometry(DraftSegment segment, boolean clearOverrides) {
        if (segment == null || segment.nodes.size() < 2) {
            return false;
        }
        DraftNode first = segment.nodes.get(0);
        DraftNode last = segment.nodes.get(segment.nodes.size() - 1);
        GeometryMode mode = GeometryMode.fromKey(segment.geometryMode);
        List<PathPoint> points = buildGeometryPoints(first.x, first.y, first.z, last.x, last.y, last.z,
                mode, segment.curveBulge, segment.verticalCurve, CatenaryConfig.get());
        if (points.size() < 2) {
            return false;
        }
        long firstId = first.id;
        long lastId = last.id;
        segment.nodes.clear();
        for (int i = 0; i < points.size(); i++) {
            PathPoint point = points.get(i);
            DraftNode node = new DraftNode();
            if (i == 0) {
                node.id = firstId;
            } else if (i == points.size() - 1) {
                node.id = lastId;
            } else {
                node.id = draft.nextId++;
            }
            node.x = point.x;
            node.y = point.y;
            node.z = point.z;
            node.yaw = point.yaw;
            node.pitch = 0.0;
            segment.nodes.add(node);
        }
        if (clearOverrides) {
            segment.supportOverrides.clear();
        }
        return true;
    }

    public static boolean setSegmentGeometry(long segmentId, GeometryMode mode) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || mode == null) {
            return false;
        }
        recordHistory();
        segment.geometryMode = mode.key();
        if (mode == GeometryMode.STRAIGHT) {
            segment.curveBulge = 0.0;
        } else if (Math.abs(segment.curveBulge) < 1e-6) {
            segment.curveBulge = geometryBulge;
        }
        boolean regenerated = regenerateSegmentGeometry(segment, true);
        markDirty();
        return regenerated;
    }

    public static boolean setSegmentBulge(long segmentId, double bulge) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || !Double.isFinite(bulge)) {
            return false;
        }
        recordHistory();
        if (GeometryMode.fromKey(segment.geometryMode) == GeometryMode.STRAIGHT) {
            segment.geometryMode = GeometryMode.ARC.key();
        }
        segment.curveBulge = clamp(bulge, -64.0, 64.0);
        boolean regenerated = regenerateSegmentGeometry(segment, true);
        markDirty();
        return regenerated;
    }

    /**
     * 调整弯曲度：有选中段时调整选中段，否则调整新建路径的默认弯曲度。
     */
    public static int adjustBulge(boolean selectedOnly, double delta) {
        geometryBulge = clamp(geometryBulge + delta, -64.0, 64.0);
        if (!selectedOnly || !hasSelectedSegments()) {
            return 0;
        }
        recordHistory();
        int changed = 0;
        for (DraftSegment segment : selectedMutableSegments()) {
            if (GeometryMode.fromKey(segment.geometryMode) == GeometryMode.STRAIGHT) {
                segment.geometryMode = GeometryMode.ARC.key();
            }
            segment.curveBulge = clamp(segment.curveBulge + delta, -64.0, 64.0);
            if (regenerateSegmentGeometry(segment, true)) {
                changed++;
            }
        }
        if (changed > 0) {
            markDirty();
        }
        return changed;
    }

    /**
     * 翻转单段曲线左右侧（弯曲反向）。
     */
    public static boolean flipSegmentCurve(long segmentId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return false;
        }
        recordHistory();
        if (GeometryMode.fromKey(segment.geometryMode) == GeometryMode.STRAIGHT) {
            segment.geometryMode = GeometryMode.ARC.key();
            segment.curveBulge = -Math.max(0.5, Math.abs(geometryBulge));
        } else {
            segment.curveBulge = -segment.curveBulge;
        }
        boolean regenerated = regenerateSegmentGeometry(segment, true);
        markDirty();
        return regenerated;
    }

    public static int flipSelectedCurve() {
        if (!hasSelectedSegments()) {
            return 0;
        }
        recordHistory();
        int changed = 0;
        for (DraftSegment segment : selectedMutableSegments()) {
            if (GeometryMode.fromKey(segment.geometryMode) == GeometryMode.STRAIGHT) {
                segment.geometryMode = GeometryMode.ARC.key();
                segment.curveBulge = -Math.max(0.5, Math.abs(geometryBulge));
            } else {
                segment.curveBulge = -segment.curveBulge;
            }
            if (regenerateSegmentGeometry(segment, true)) {
                changed++;
            }
        }
        if (changed > 0) {
            markDirty();
        }
        return changed;
    }

    /**
     * 反向单段节点顺序（曲线反转），保留支撑微调并重映射索引。
     */
    public static boolean reverseSegment(long segmentId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || segment.nodes.size() < 2) {
            return false;
        }
        recordHistory();
        int supportCount = layoutSupports(segment).size();
        List<DraftNode> reversed = new ArrayList<>(segment.nodes.size());
        for (int i = segment.nodes.size() - 1; i >= 0; i--) {
            DraftNode node = segment.nodes.get(i);
            node.yaw = normalizeYaw(node.yaw + 180.0);
            reversed.add(node);
        }
        segment.nodes = reversed;
        segment.curveBulge = -segment.curveBulge;
        if (segment.connectorsCustomized && segment.connectors != null) {
            List<DraftConnector> reversedConnectors = new ArrayList<>(segment.connectors.size());
            for (int i = segment.connectors.size() - 1; i >= 0; i--) {
                DraftConnector connector = segment.connectors.get(i);
                connector.yaw = normalizeYaw(connector.yaw + 180.0);
                reversedConnectors.add(connector);
            }
            segment.connectors = reversedConnectors;
        }
        if (segment.supportOverrides != null && supportCount > 0) {
            for (DraftSupportOverride override : segment.supportOverrides) {
                if (override != null) {
                    override.index = Math.max(0, Math.min(supportCount - 1, supportCount - 1 - override.index));
                }
            }
        }
        markDirty();
        return true;
    }

    /**
     * 按存储的几何参数重算单段节点（局部重算）。
     */
    public static boolean recomputeSegment(long segmentId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return false;
        }
        recordHistory();
        boolean regenerated = regenerateSegmentGeometry(segment, true);
        if (regenerated) {
            markDirty();
        }
        return regenerated;
    }

    public static int recomputeSelected() {
        if (!hasSelectedSegments()) {
            return 0;
        }
        recordHistory();
        int changed = 0;
        for (DraftSegment segment : selectedMutableSegments()) {
            if (regenerateSegmentGeometry(segment, true)) {
                changed++;
            }
        }
        if (changed > 0) {
            markDirty();
        }
        return changed;
    }

    /**
     * 双指手势实时调整曲率与坡度（不记录撤销，由调用方在开始时记录）。
     */
    public static boolean applyGestureGeometrySilent(long segmentId, double bulge, double startY, double endY) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || segment.nodes.size() < 2 || !isFinite(bulge, startY, endY)) {
            return false;
        }
        segment.nodes.get(0).y = startY;
        segment.nodes.get(segment.nodes.size() - 1).y = endY;
        if (GeometryMode.fromKey(segment.geometryMode) == GeometryMode.STRAIGHT
                && Math.abs(bulge) > 1e-4) {
            segment.geometryMode = GeometryMode.ARC.key();
        }
        segment.curveBulge = clamp(bulge, -64.0, 64.0);
        regenerateSegmentGeometry(segment, false);
        markDirty();
        return true;
    }

    public static int adjustSelectedSlope(double delta) {
        if (!isFinite(delta) || delta == 0.0) {
            return 0;
        }
        List<DraftSegment> selected = selectedMutableSegments();
        if (selected.isEmpty()) {
            return 0;
        }
        recordHistory();
        int changed = 0;
        for (DraftSegment segment : selected) {
            int count = segment.nodes.size();
            if (count < 2) {
                continue;
            }
            for (int i = 0; i < count; i++) {
                segment.nodes.get(i).y += delta * i / (double) (count - 1);
            }
            changed++;
        }
        if (changed > 0) {
            markDirty();
        }
        return changed;
    }

    public static boolean applySegmentEndpoints(long segmentId, double x1, double y1, double z1,
                                                double x2, double y2, double z2, double bulge) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || segment.nodes.size() < 2
                || !isFinite(x1, y1, z1, x2, y2, z2, bulge)) {
            return false;
        }
        if (Math.hypot(x2 - x1, z2 - z1) < 0.25) {
            return false;
        }
        recordHistory();
        DraftNode first = segment.nodes.get(0);
        DraftNode last = segment.nodes.get(segment.nodes.size() - 1);
        first.x = x1;
        first.y = y1;
        first.z = z1;
        last.x = x2;
        last.y = y2;
        last.z = z2;
        if (GeometryMode.fromKey(segment.geometryMode) == GeometryMode.STRAIGHT
                && Math.abs(bulge) > 1e-4) {
            segment.geometryMode = GeometryMode.ARC.key();
        }
        segment.curveBulge = clamp(bulge, -64.0, 64.0);
        regenerateSegmentGeometry(segment, true);
        markDirty();
        return true;
    }

    public static boolean isSegmentEndpoint(long segmentId, long nodeId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || segment.nodes.size() < 2 || nodeId < 0) {
            return false;
        }
        return segment.nodes.get(0).id == nodeId || segment.nodes.get(segment.nodes.size() - 1).id == nodeId;
    }

    /**
     * 从已有段端点续接新路径：起点与段端点重合时按当前几何模式追加/前插节点。
     */
    public static long extendPathSegment(long segmentId, double x1, double y1, double z1,
                                         double x2, double y2, double z2) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || segment.nodes.size() < 2 || !isFinite(x1, y1, z1, x2, y2, z2)) {
            return -1L;
        }
        if (Math.hypot(x2 - x1, z2 - z1) < 0.25) {
            return -1L;
        }
        List<PathPoint> points = buildGeometryPoints(x1, y1, z1, x2, y2, z2, geometryMode, geometryBulge,
                verticalCurve, CatenaryConfig.get());
        if (points.size() < 2) {
            return -1L;
        }
        DraftNode first = segment.nodes.get(0);
        DraftNode last = segment.nodes.get(segment.nodes.size() - 1);
        boolean prepend = Math.hypot(first.x - x1, first.z - z1) < Math.hypot(last.x - x1, last.z - z1);
        recordHistory();
        if (prepend) {
            for (int i = points.size() - 1; i >= 1; i--) {
                PathPoint point = points.get(i);
                DraftNode node = new DraftNode();
                node.id = draft.nextId++;
                node.x = point.x;
                node.y = point.y;
                node.z = point.z;
                node.yaw = normalizeYaw(point.yaw + 180.0);
                node.pitch = 0.0;
                segment.nodes.add(0, node);
            }
        } else {
            for (int i = 1; i < points.size(); i++) {
                PathPoint point = points.get(i);
                DraftNode node = new DraftNode();
                node.id = draft.nextId++;
                node.x = point.x;
                node.y = point.y;
                node.z = point.z;
                node.yaw = point.yaw;
                node.pitch = 0.0;
                segment.nodes.add(node);
            }
        }
        segment.geometryMode = GeometryMode.STRAIGHT.key();
        segment.curveBulge = 0.0;
        segment.verticalCurve = false;
        markDirty();
        return segment.id;
    }

    public static String cycleSegmentForcedForm(long segmentId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return null;
        }
        recordHistory();
        segment.forcedForm = SupportRules.cycleForm(segment.forcedForm);
        markDirty();
        return segment.forcedForm;
    }

    public static String forcedFormDisplay(String form) {
        if (!SupportRules.isValidForm(form)) {
            return tr("editor.mtr_catenary_tool.form_auto");
        }
        return tr("settings.mtr_catenary_tool.mapping.part." + form);
    }

    // ---------------------------------------------------------------------
    // 连接器节点（自动生成 / 手动增删 / 顺序调整）
    // ---------------------------------------------------------------------

    private static final class PolylineProjection {
        double x;
        double y;
        double z;
        double yaw;
        double tangentX;
        double tangentZ;
        double distance;
    }

    private static PolylineProjection projectOnPolyline(List<DraftNode> nodes, double worldX, double worldZ) {
        PolylineProjection best = null;
        double bestDist = Double.MAX_VALUE;
        double cumulative = 0.0;
        for (int i = 1; i < nodes.size(); i++) {
            DraftNode a = nodes.get(i - 1);
            DraftNode b = nodes.get(i);
            double dx = b.x - a.x;
            double dz = b.z - a.z;
            double len2 = dx * dx + dz * dz;
            if (len2 < 1e-9) {
                continue;
            }
            double len = Math.sqrt(len2);
            double t = ((worldX - a.x) * dx + (worldZ - a.z) * dz) / len2;
            t = Math.max(0.0, Math.min(1.0, t));
            double px = a.x + dx * t;
            double pz = a.z + dz * t;
            double dist = Math.hypot(worldX - px, worldZ - pz);
            if (dist < bestDist) {
                bestDist = dist;
                PolylineProjection projection = new PolylineProjection();
                projection.x = px;
                projection.y = a.y + (b.y - a.y) * t;
                projection.z = pz;
                projection.tangentX = dx / len;
                projection.tangentZ = dz / len;
                projection.yaw = normalizeYaw(Math.toDegrees(Math.atan2(dx, dz)));
                projection.distance = cumulative + len * t;
                best = projection;
            }
            cumulative += len;
        }
        return best;
    }

    public static List<DraftConnector> listConnectors(DraftSegment segment) {
        List<DraftConnector> result = new ArrayList<>();
        if (segment == null) {
            return result;
        }
        if (segment.connectorsCustomized) {
            if (segment.connectors != null) {
                for (DraftConnector connector : segment.connectors) {
                    if (connector != null) {
                        result.add(connector.copy());
                    }
                }
            }
            return result;
        }
        for (Support support : layoutSupports(segment)) {
            if (support.avoided) {
                continue;
            }
            DraftConnector connector = new DraftConnector();
            connector.id = -(support.index + 1L);
            connector.x = support.anchorX;
            connector.y = support.anchorY;
            connector.z = support.anchorZ;
            connector.yaw = support.yaw;
            result.add(connector);
        }
        return result;
    }

    public static List<DraftConnector> listConnectors(long segmentId) {
        return listConnectors(getSegment(segmentId));
    }

    private static void materializeConnectors(DraftSegment segment) {
        if (segment.connectorsCustomized) {
            if (segment.connectors == null) {
                segment.connectors = new ArrayList<>();
            }
            return;
        }
        List<DraftConnector> auto = listConnectors(segment);
        segment.connectors = new ArrayList<>(auto.size());
        for (DraftConnector connector : auto) {
            DraftConnector copy = connector.copy();
            copy.id = draft.nextId++;
            segment.connectors.add(copy);
        }
        segment.connectorsCustomized = true;
    }

    public static long addConnectorAt(long segmentId, double worldX, double worldZ) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || segment.nodes.size() < 2) {
            return -1L;
        }
        PolylineProjection projection = projectOnPolyline(segment.nodes, worldX, worldZ);
        if (projection == null) {
            return -1L;
        }
        CatenaryConfig config = CatenaryConfig.get();
        recordHistory();
        materializeConnectors(segment);
        DraftConnector connector = new DraftConnector();
        connector.id = draft.nextId++;
        connector.x = projection.x;
        connector.y = projection.y + config.profile.supportHeight;
        connector.z = projection.z;
        connector.yaw = snapYaw(projection.yaw);
        int insertAt = segment.connectors.size();
        for (int i = 0; i < segment.connectors.size(); i++) {
            DraftConnector existing = segment.connectors.get(i);
            PolylineProjection existingProjection = projectOnPolyline(segment.nodes, existing.x, existing.z);
            if (existingProjection != null && existingProjection.distance > projection.distance) {
                insertAt = i;
                break;
            }
        }
        segment.connectors.add(insertAt, connector);
        markDirty();
        return connector.id;
    }

    public static long removeNearestConnector(long segmentId, double worldX, double worldZ, double maxDistance) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return -1L;
        }
        List<DraftConnector> effective = listConnectors(segment);
        int bestIndex = -1;
        double bestDist = maxDistance;
        for (int i = 0; i < effective.size(); i++) {
            DraftConnector connector = effective.get(i);
            double dist = Math.hypot(connector.x - worldX, connector.z - worldZ);
            if (dist <= bestDist) {
                bestDist = dist;
                bestIndex = i;
            }
        }
        if (bestIndex < 0) {
            return -1L;
        }
        long removedId = effective.get(bestIndex).id;
        recordHistory();
        materializeConnectors(segment);
        if (bestIndex < segment.connectors.size()) {
            removedId = segment.connectors.remove(bestIndex).id;
        }
        markDirty();
        return removedId;
    }

    public static boolean moveNearestConnector(long segmentId, double worldX, double worldZ,
                                               double maxDistance, int delta) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || delta == 0) {
            return false;
        }
        List<DraftConnector> effective = listConnectors(segment);
        int bestIndex = -1;
        double bestDist = maxDistance;
        for (int i = 0; i < effective.size(); i++) {
            DraftConnector connector = effective.get(i);
            double dist = Math.hypot(connector.x - worldX, connector.z - worldZ);
            if (dist <= bestDist) {
                bestDist = dist;
                bestIndex = i;
            }
        }
        int target = bestIndex + delta;
        if (bestIndex < 0 || target < 0 || target >= effective.size()) {
            return false;
        }
        recordHistory();
        materializeConnectors(segment);
        if (target < segment.connectors.size()) {
            Collections.swap(segment.connectors, bestIndex, target);
        }
        markDirty();
        return true;
    }

    public static boolean clearCustomConnectors(long segmentId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return false;
        }
        if (!segment.connectorsCustomized && (segment.connectors == null || segment.connectors.isEmpty())) {
            return false;
        }
        recordHistory();
        segment.connectorsCustomized = false;
        if (segment.connectors != null) {
            segment.connectors.clear();
        }
        markDirty();
        return true;
    }

    // ---------------------------------------------------------------------
    // 指标与生成前校验
    // ---------------------------------------------------------------------

    public static final class Metrics {
        public static final Metrics EMPTY = new Metrics(0.0, 0.0, Double.POSITIVE_INFINITY, 0.0, 0.0);
        public final double length;
        public final double slopePercent;
        public final double minRadius;
        public final double maxTurnDegrees;
        public final double maxSpan;

        public Metrics(double length, double slopePercent, double minRadius, double maxTurnDegrees, double maxSpan) {
            this.length = length;
            this.slopePercent = slopePercent;
            this.minRadius = minRadius;
            this.maxTurnDegrees = maxTurnDegrees;
            this.maxSpan = maxSpan;
        }

        public String modeKey() {
            if (slopePercent > 0.5) {
                return "hud.mtr_catenary_tool.mode.slope";
            }
            if (maxTurnDegrees > 2.0) {
                return "hud.mtr_catenary_tool.mode.curve";
            }
            return "hud.mtr_catenary_tool.mode.straight";
        }

        public String radiusLabel() {
            return Double.isFinite(minRadius) ? format("%.1f", minRadius) : "-";
        }

        public String slopeLabel() {
            return format("%.2f%%", slopePercent);
        }

        public String lengthLabel() {
            return format("%.1f", length);
        }
    }

    public static final class Validation {
        public final boolean valid;
        public final List<Text> issues;
        public final Metrics metrics;
        public final int segments;
        public final int nodes;
        public final boolean styleCalibrated;
        public final boolean selectedOnly;

        Validation(boolean valid, List<Text> issues, Metrics metrics, int segments, int nodes,
                   boolean styleCalibrated, boolean selectedOnly) {
            this.valid = valid;
            this.issues = issues;
            this.metrics = metrics;
            this.segments = segments;
            this.nodes = nodes;
            this.styleCalibrated = styleCalibrated;
            this.selectedOnly = selectedOnly;
        }
    }

    public static Metrics metricsOf(List<DraftSegment> segments) {
        double length = 0.0;
        double vertical = 0.0;
        double horizontal = 0.0;
        double minRadius = Double.POSITIVE_INFINITY;
        double maxTurn = 0.0;
        double maxSpan = 0.0;
        for (DraftSegment segment : segments) {
            List<DraftNode> nodes = segment.nodes;
            for (int i = 1; i < nodes.size(); i++) {
                DraftNode a = nodes.get(i - 1);
                DraftNode b = nodes.get(i);
                double dx = b.x - a.x;
                double dy = b.y - a.y;
                double dz = b.z - a.z;
                double horizontalStep = Math.hypot(dx, dz);
                length += Math.sqrt(dx * dx + dy * dy + dz * dz);
                horizontal += horizontalStep;
                vertical += Math.abs(dy);
                maxSpan = Math.max(maxSpan, horizontalStep);
            }
            for (int i = 1; i + 1 < nodes.size(); i++) {
                DraftNode a = nodes.get(i - 1);
                DraftNode b = nodes.get(i);
                DraftNode c = nodes.get(i + 1);
                double abx = b.x - a.x;
                double abz = b.z - a.z;
                double bcx = c.x - b.x;
                double bcz = c.z - b.z;
                double ab = Math.hypot(abx, abz);
                double bc = Math.hypot(bcx, bcz);
                double acx = c.x - a.x;
                double acz = c.z - a.z;
                double ac = Math.hypot(acx, acz);
                if (ab < 1e-6 || bc < 1e-6) {
                    continue;
                }
                double dot = (abx * bcx + abz * bcz) / (ab * bc);
                dot = Math.max(-1.0, Math.min(1.0, dot));
                maxTurn = Math.max(maxTurn, Math.toDegrees(Math.acos(dot)));
                double cross = Math.abs(abx * bcz - abz * bcx);
                if (cross > 1e-6) {
                    double radius = ab * bc * ac / (2.0 * cross);
                    if (Double.isFinite(radius)) {
                        minRadius = Math.min(minRadius, radius);
                    }
                }
            }
        }
        double slope = horizontal > 1e-6 ? vertical / horizontal * 100.0 : 0.0;
        return new Metrics(length, slope, minRadius, maxTurn, maxSpan);
    }

    public static Metrics draftMetrics() {
        return metricsOf(draft.segments);
    }

    public static Metrics selectionMetrics() {
        List<DraftSegment> selected = selectedMutableSegments();
        return metricsOf(selected.isEmpty() ? draft.segments : selected);
    }

    public static Validation validate(boolean selectedOnly) {
        List<DraftSegment> segments = selectedOnly && hasSelectedSegments()
                ? selectedMutableSegments() : draft.segments;
        List<Text> issues = new ArrayList<>();
        CatenaryConfig config = CatenaryConfig.get();
        if (segments.isEmpty()) {
            issues.add(Text.translatable("validation.mtr_catenary_tool.empty"));
        }
        int nodes = 0;
        for (DraftSegment segment : segments) {
            nodes += segment.nodes.size();
            collectGeometryIssues(segment, config, issues);
        }
        Metrics metrics = metricsOf(segments);
        if (!segments.isEmpty() && metrics.length < config.sampling.minSegmentLength) {
            issues.add(Text.translatable("validation.mtr_catenary_tool.too_short",
                    format("%.1f", metrics.length), format("%.1f", config.sampling.minSegmentLength)));
        }
        if (config.checkbox.checkCurveRadius && Double.isFinite(metrics.minRadius)
                && metrics.minRadius < config.profile.curveMinRadius) {
            issues.add(Text.translatable("validation.mtr_catenary_tool.radius",
                    format("%.1f", metrics.minRadius), format("%.1f", config.profile.curveMinRadius)));
        }
        ModCompatibility.Report report = ClientHooks.compatibility();
        boolean checkDeps = config.checkbox.checkMtrVersion || config.checkbox.checkMsdVersion;
        if (checkDeps && !report.ok()) {
            issues.add(Text.translatable("validation.mtr_catenary_tool.deps", report.summary()));
        }
        List<String> checkedStyles = new ArrayList<>();
        if (segments.isEmpty()) {
            checkedStyles.add(getStyleId());
        } else {
            for (DraftSegment segment : segments) {
                String style = segmentStyleId(segment);
                if (!checkedStyles.contains(style)) {
                    checkedStyles.add(style);
                }
            }
        }
        boolean calibrated = true;
        for (String style : checkedStyles) {
            if (!isStyleCalibrated(style)) {
                calibrated = false;
                issues.add(Text.translatable("validation.mtr_catenary_tool.style_uncalibrated",
                        styleName(style)));
            }
        }
        appendConfigIssues(config, segments, checkedStyles, issues);
        appendCollisionIssues(config, segments, issues);
        if (config.checkbox.checkConnectionNodes) {
            for (DraftSegment segment : segments) {
                appendConnectorIssues(config, segment, issues);
            }
        }
        return new Validation(issues.isEmpty(), issues, metrics, segments.size(), nodes, calibrated,
                selectedOnly && hasSelectedSegments());
    }

    private static void appendConfigIssues(CatenaryConfig config, List<DraftSegment> segments,
                                           List<String> checkedStyles, List<Text> issues) {
        if (config.checkbox.checkTemplateComplete) {
            for (String style : checkedStyles) {
                List<String> missing = new ArrayList<>();
                for (String partId : requiredPartsForStyle(style)) {
                    CatenaryConfig.MsdPart part = findPartForStyle(config, style, partId);
                    if (part == null || part.blockIds == null || part.blockIds.isEmpty()) {
                        missing.add(partId);
                    }
                }
                if (!missing.isEmpty()) {
                    issues.add(Text.translatable("validation.mtr_catenary_tool.template_incomplete",
                            styleName(style), String.join(",", missing)));
                }
            }
        }
        if (config.checkbox.checkConnectionNodes) {
            for (String style : checkedStyles) {
                CatenaryConfig.MsdPart node = findPartForStyle(config, style, "node");
                if (node == null || node.blockIds == null || node.blockIds.isEmpty()) {
                    issues.add(Text.translatable("validation.mtr_catenary_tool.connection_nodes",
                            styleName(style)));
                    break;
                }
            }
        }
        if (config.checkbox.checkBlockExists || config.checkbox.preventNonMsdGeneration
                || config.checkbox.warnNonMsdBlocks) {
            List<String> nonMsd = new ArrayList<>();
            List<String> missingBlocks = new ArrayList<>();
            List<CatenaryConfig.MsdPart> allParts = new ArrayList<>();
            if (config.msdMapping != null && config.msdMapping.parts != null) {
                allParts.addAll(config.msdMapping.parts);
            }
            for (String style : checkedStyles) {
                if (style != null && style.startsWith("style_")) {
                    allParts.addAll(styleParts(style));
                }
            }
            for (CatenaryConfig.MsdPart part : allParts) {
                if (part == null || part.blockIds == null) {
                    continue;
                }
                for (String blockId : part.blockIds) {
                    if (!CatenaryConfig.isMsdBlockId(blockId)) {
                        if (!nonMsd.contains(blockId)) {
                            nonMsd.add(blockId);
                        }
                    }
                }
                if (config.checkbox.checkBlockExists && !part.blockIds.isEmpty()) {
                    boolean exists = false;
                    for (String blockId : part.blockIds) {
                        Identifier id = Identifier.tryParse(blockId);
                        if (id != null && Registries.BLOCK.containsId(id)) {
                            exists = true;
                            break;
                        }
                    }
                    if (!exists && part.primaryBlockId() != null && !missingBlocks.contains(part.primaryBlockId())) {
                        missingBlocks.add(part.primaryBlockId());
                    }
                }
            }
            if (!nonMsd.isEmpty() && (config.checkbox.preventNonMsdGeneration || config.checkbox.warnNonMsdBlocks)) {
                issues.add(Text.translatable("validation.mtr_catenary_tool.non_msd", String.join(",", nonMsd)));
            }
            if (config.checkbox.checkBlockExists && !missingBlocks.isEmpty()) {
                issues.add(Text.translatable("validation.mtr_catenary_tool.block_missing",
                        String.join(",", missingBlocks)));
            }
        }
        if (config.checkbox.checkDropperSpacing
                && config.profile.dropperSpacing > config.profile.mastSpacing + 1e-6) {
            issues.add(Text.translatable("validation.mtr_catenary_tool.dropper_spacing",
                    format("%.1f", config.profile.dropperSpacing), format("%.1f", config.profile.mastSpacing)));
        }
        if (!config.checkbox.checkSpanLength && !config.checkbox.checkAnchorPoints
                && !config.checkbox.checkHeightClearance && !config.checkbox.checkOverlap) {
            return;
        }
        Set<BlockPos> polePositions = new HashSet<>();
        for (DraftSegment segment : segments) {
            List<Support> supports = layoutSupports(segment);
            if (supports.isEmpty()) {
                continue;
            }
            String label = segment.id + (segment.name == null || segment.name.isEmpty() ? "" : " " + segment.name);
            String style = segmentStyleId(segment);
            String kind = SupportRules.styleKind(styleTemplateOf(style));
            CatenaryConfig.MsdPart armPart = findPartForStyle(config, style, kind);
            double minHeight = Double.NEGATIVE_INFINITY;
            double maxHeight = Double.POSITIVE_INFINITY;
            if (armPart != null) {
                minHeight = Math.min(armPart.minHeight, armPart.maxHeight);
                maxHeight = Math.max(armPart.minHeight, armPart.maxHeight);
            }
            boolean spanReported = false;
            boolean anchorReported = false;
            boolean heightReported = false;
            boolean overlapReported = false;
            for (Support support : supports) {
                if (support.avoided) {
                    continue;
                }
                if (config.checkbox.checkSpanLength && !spanReported && support.index > 0
                        && support.spacing > config.profile.mastSpacing * 1.5 + 1e-6) {
                    issues.add(Text.translatable("validation.mtr_catenary_tool.span_length", label,
                            format("%.1f", support.spacing), format("%.1f", config.profile.mastSpacing * 1.5)));
                    spanReported = true;
                }
                if (armPart != null && !anchorReported && config.checkbox.checkAnchorPoints) {
                    double anchorHeight = support.anchorY - support.centerY;
                    if (anchorHeight < minHeight - 1e-6 || anchorHeight > maxHeight + 1e-6) {
                        issues.add(Text.translatable("validation.mtr_catenary_tool.anchor_points", label,
                                String.valueOf(support.index + 1), format("%.2f", anchorHeight)));
                        anchorReported = true;
                    }
                }
                if (armPart != null && !heightReported && config.checkbox.checkHeightClearance) {
                    if (support.height < minHeight - 1e-6 || support.height > maxHeight + 1e-6) {
                        issues.add(Text.translatable("validation.mtr_catenary_tool.height_clearance", label,
                                String.valueOf(support.index + 1), format("%.2f", support.height),
                                format("%.2f", minHeight), format("%.2f", maxHeight)));
                        heightReported = true;
                    }
                }
                if (config.checkbox.checkOverlap && !overlapReported) {
                    BlockPos polePos = new BlockPos(
                            (int) Math.floor(support.poleRequired ? support.poleX : support.anchorX),
                            (int) Math.floor(support.centerY),
                            (int) Math.floor(support.poleRequired ? support.poleZ : support.anchorZ));
                    if (!polePositions.add(polePos)) {
                        issues.add(Text.translatable("validation.mtr_catenary_tool.overlap", label,
                                String.valueOf(support.index + 1)));
                        overlapReported = true;
                    }
                }
            }
        }
    }

    /**
     * 生成前校验：有选区时仅校验选中段，否则校验全部草稿。
     */
    public static Validation validateForGeneration() {
        return validate(hasSelectedSegments());
    }

    public static boolean isSegmentValid(DraftSegment segment) {
        if (segment == null) {
            return false;
        }
        CatenaryConfig config = CatenaryConfig.get();
        List<Text> issues = new ArrayList<>();
        collectGeometryIssues(segment, config, issues);
        if (config.checkbox.checkCollision) {
            for (EditorCollision.Hit hit : collisionHits()) {
                if (hit.segmentId == segment.id) {
                    issues.add(Text.translatable("validation.mtr_catenary_tool.collision",
                            segmentLabel(segment), String.valueOf(hit.supportIndex + 1), hit.blockName,
                            hit.x + ", " + hit.y + ", " + hit.z));
                    break;
                }
            }
        }
        if (config.checkbox.checkConnectionNodes) {
            appendConnectorIssues(config, segment, issues);
        }
        return issues.isEmpty();
    }

    private static void appendConnectorIssues(CatenaryConfig config, DraftSegment segment, List<Text> issues) {
        if (config == null || segment == null || segment.nodes.size() < 2) {
            return;
        }
        List<DraftConnector> connectors = listConnectors(segment);
        if (connectors.isEmpty()) {
            return;
        }
        String label = segmentLabel(segment);
        boolean duplicateReported = false;
        boolean misplacedReported = false;
        for (int i = 0; i < connectors.size(); i++) {
            DraftConnector connector = connectors.get(i);
            if (!duplicateReported) {
                for (int j = i + 1; j < connectors.size(); j++) {
                    DraftConnector other = connectors.get(j);
                    if (Math.hypot(connector.x - other.x, connector.z - other.z) < 0.5
                            && Math.abs(connector.y - other.y) < 0.5) {
                        issues.add(Text.translatable("validation.mtr_catenary_tool.connector_duplicate",
                                label, String.valueOf(i + 1), String.valueOf(j + 1)));
                        duplicateReported = true;
                        break;
                    }
                }
            }
            if (!misplacedReported) {
                PolylineProjection projection = projectOnPolyline(segment.nodes, connector.x, connector.z);
                if (projection == null) {
                    continue;
                }
                double lateral = Math.hypot(connector.x - projection.x, connector.z - projection.z);
                double heightOffset = connector.y - (projection.y + config.profile.supportHeight);
                double maxLateral = Math.max(2.0,
                        config.profile.stagger + config.profile.poleOffset + 1.0);
                if (lateral > maxLateral || Math.abs(heightOffset) > 3.0) {
                    issues.add(Text.translatable("validation.mtr_catenary_tool.connector_off_path",
                            label, String.valueOf(i + 1)));
                    misplacedReported = true;
                }
            }
        }
    }

    private static void collectGeometryIssues(DraftSegment segment, CatenaryConfig config, List<Text> issues) {
        String label = segment.id + (segment.name == null || segment.name.isEmpty() ? "" : " " + segment.name);
        if (segment.nodes.size() < 2) {
            issues.add(Text.translatable("validation.mtr_catenary_tool.too_few_nodes", label));
            return;
        }
        if (!isSegmentValidGeometry(segment, config, issues, label)) {
            // 问题已写入 issues
        }
    }

    private static boolean isSegmentValidGeometry(DraftSegment segment, CatenaryConfig config,
                                                  List<Text> issues, String label) {
        List<DraftNode> nodes = segment.nodes;
        for (int i = 1; i < nodes.size(); i++) {
            DraftNode a = nodes.get(i - 1);
            DraftNode b = nodes.get(i);
            double dx = b.x - a.x;
            double dy = b.y - a.y;
            double dz = b.z - a.z;
            double horizontal = Math.hypot(dx, dz);
            if (horizontal > config.sampling.maxInterval) {
                issues.add(Text.translatable("validation.mtr_catenary_tool.interval", label,
                        format("%.1f", horizontal), format("%.1f", config.sampling.maxInterval)));
                break;
            }
        }
        for (int i = 1; i + 1 < nodes.size(); i++) {
            DraftNode a = nodes.get(i - 1);
            DraftNode b = nodes.get(i);
            DraftNode c = nodes.get(i + 1);
            double dx1 = b.x - a.x;
            double dy1 = b.y - a.y;
            double dz1 = b.z - a.z;
            double dx2 = c.x - b.x;
            double dy2 = c.y - b.y;
            double dz2 = c.z - b.z;
            double horizontal = Math.hypot(dx1, dz1);
            double slope = horizontal > 1e-6 ? Math.abs(dy1) / horizontal * 100.0 : 0.0;
            if (slope > config.sampling.maxSlope) {
                issues.add(Text.translatable("validation.mtr_catenary_tool.slope", label,
                        format("%.2f", slope), format("%.2f", config.sampling.maxSlope)));
                break;
            }
            double abx = dx1;
            double abz = dz1;
            double bcx = dx2;
            double bcz = dz2;
            double ab = Math.hypot(abx, abz);
            double bc = Math.hypot(bcx, bcz);
            if (ab < 1e-6 || bc < 1e-6) {
                continue;
            }
            double dot = (abx * bcx + abz * bcz) / (ab * bc);
            double angle = Math.toDegrees(Math.acos(Math.max(-1.0, Math.min(1.0, dot))));
            if (angle > config.sampling.maxAngle) {
                issues.add(Text.translatable("validation.mtr_catenary_tool.angle", label,
                        format("%.1f", angle), format("%.1f", config.sampling.maxAngle)));
                break;
            }
        }
        return issues.isEmpty();
    }

    // ---------------------------------------------------------------------
    // 碰撞检测与自动修复
    // ---------------------------------------------------------------------

    private static long collisionCacheRevision = Long.MIN_VALUE;
    private static long collisionCacheTime = 0L;
    private static List<EditorCollision.Hit> collisionCache = List.of();

    public static List<EditorCollision.Hit> collisionHits() {
        CatenaryConfig config = CatenaryConfig.get();
        if (config == null || !config.checkbox.checkCollision) {
            return List.of();
        }
        MinecraftClient client = MinecraftClient.getInstance();
        if (client == null || client.world == null) {
            return List.of();
        }
        long now = System.currentTimeMillis();
        if (collisionCacheRevision == revision && collisionCacheTime > 0L && now - collisionCacheTime < 750L) {
            return collisionCache;
        }
        collisionCache = EditorCollision.check(client.world, draft.segments);
        collisionCacheRevision = revision;
        collisionCacheTime = now;
        return collisionCache;
    }

    private static void invalidateCollisionCache() {
        collisionCacheRevision = Long.MIN_VALUE;
        collisionCacheTime = 0L;
    }

    private static String segmentLabel(DraftSegment segment) {
        return segment.id + (segment.name == null || segment.name.isEmpty() ? "" : " " + segment.name);
    }

    private static void appendCollisionIssues(CatenaryConfig config, List<DraftSegment> segments, List<Text> issues) {
        if (config == null || !config.checkbox.checkCollision) {
            return;
        }
        List<EditorCollision.Hit> hits = collisionHits();
        if (hits.isEmpty() || segments.isEmpty()) {
            return;
        }
        Set<Long> inScope = new HashSet<>();
        for (DraftSegment segment : segments) {
            inScope.add(segment.id);
        }
        Set<Long> reported = new HashSet<>();
        for (EditorCollision.Hit hit : hits) {
            if (!inScope.contains(hit.segmentId) || !reported.add(hit.segmentId)) {
                continue;
            }
            DraftSegment hitSegment = null;
            for (DraftSegment segment : segments) {
                if (segment.id == hit.segmentId) {
                    hitSegment = segment;
                    break;
                }
            }
            String label = hitSegment == null ? String.valueOf(hit.segmentId) : segmentLabel(hitSegment);
            issues.add(Text.translatable("validation.mtr_catenary_tool.collision", label,
                    String.valueOf(hit.supportIndex + 1), hit.blockName,
                    hit.x + ", " + hit.y + ", " + hit.z));
        }
    }

    public static final class FixResult {
        public int fixed;
        public int remainingIssues;
        public final List<String> notes = new ArrayList<>();

        public boolean changed() {
            return fixed > 0;
        }
    }

    /**
     * 一键修复：重采样/平滑转角/修正坡度/收紧曲线半径，并横向微调碰撞支撑。
     */
    public static FixResult applyAutoFixes(boolean selectedOnly) {
        FixResult result = new FixResult();
        CatenaryConfig config = CatenaryConfig.get();
        List<DraftSegment> targets = selectedOnly && hasSelectedSegments()
                ? selectedMutableSegments() : draft.segments;
        if (targets.isEmpty()) {
            result.remainingIssues = validate(selectedOnly).issues.size();
            return result;
        }
        List<boolean[]> flags = new ArrayList<>(targets.size());
        boolean anyFixable = false;
        for (DraftSegment segment : targets) {
            boolean[] flag = new boolean[]{
                    needsAngleFix(segment, config),
                    needsIntervalFix(segment, config),
                    needsSlopeFix(segment, config),
                    needsRadiusFix(segment, config)
            };
            flags.add(flag);
            if (flag[0] || flag[1] || flag[2] || flag[3]) {
                anyFixable = true;
            }
        }
        MinecraftClient client = MinecraftClient.getInstance();
        boolean hasWorld = client != null && client.world != null;
        List<EditorCollision.Hit> preHits = config.checkbox.checkCollision && hasWorld ? collisionHits() : List.of();
        boolean hasCollisionTarget = false;
        for (EditorCollision.Hit hit : preHits) {
            if (!selectedOnly || !hasSelectedSegments() || selectedSegmentIds.contains(hit.segmentId)) {
                hasCollisionTarget = true;
                break;
            }
        }
        if (!anyFixable && !hasCollisionTarget) {
            result.remainingIssues = validate(selectedOnly).issues.size();
            return result;
        }
        recordHistory();
        for (int i = 0; i < targets.size(); i++) {
            DraftSegment segment = targets.get(i);
            boolean[] flag = flags.get(i);
            if (!flag[0] && !flag[1] && !flag[2] && !flag[3]) {
                continue;
            }
            boolean changedSegment = false;
            if (flag[0]) {
                smoothSegmentPolyline(segment, 2);
                resampleSegmentPolyline(segment, config);
                result.fixed++;
                result.notes.add(tr("editor.mtr_catenary_tool.fix_smooth_angle", segment.id));
                changedSegment = true;
            } else if (flag[1]) {
                resampleSegmentPolyline(segment, config);
                result.fixed++;
                result.notes.add(tr("editor.mtr_catenary_tool.fix_resample", segment.id));
                changedSegment = true;
            }
            if (flag[2] && flattenSegmentSlope(segment, config)) {
                result.fixed++;
                result.notes.add(tr("editor.mtr_catenary_tool.fix_slope", segment.id));
                changedSegment = true;
            }
            if (flag[3] && shrinkSegmentCurve(segment, config)) {
                result.fixed++;
                result.notes.add(tr("editor.mtr_catenary_tool.fix_curve_radius", segment.id));
                changedSegment = true;
            }
            if (changedSegment) {
                resampleSegmentPolyline(segment, config);
            }
        }
        invalidateCollisionCache();
        if (config.checkbox.checkCollision && hasWorld) {
            int nudged = 0;
            for (EditorCollision.Hit hit : collisionHits()) {
                if (selectedOnly && hasSelectedSegments() && !selectedSegmentIds.contains(hit.segmentId)) {
                    continue;
                }
                DraftSegment segment = mutableSegment(hit.segmentId);
                if (segment != null && nudgeSupportOutOfCollision(client.world, segment, hit.supportIndex)) {
                    nudged++;
                }
            }
            if (nudged > 0) {
                result.fixed += nudged;
                result.notes.add(tr("editor.mtr_catenary_tool.fix_support_nudge", nudged));
            }
        }
        markDirty();
        invalidateCollisionCache();
        result.remainingIssues = validate(selectedOnly).issues.size();
        return result;
    }

    private static boolean needsIntervalFix(DraftSegment segment, CatenaryConfig config) {
        List<DraftNode> nodes = segment.nodes;
        for (int i = 1; i < nodes.size(); i++) {
            DraftNode a = nodes.get(i - 1);
            DraftNode b = nodes.get(i);
            if (Math.hypot(b.x - a.x, b.z - a.z) > config.sampling.maxInterval) {
                return true;
            }
        }
        return false;
    }

    private static boolean needsAngleFix(DraftSegment segment, CatenaryConfig config) {
        if (segment.nodes.size() < 3) {
            return false;
        }
        return metricsOf(List.of(segment)).maxTurnDegrees > config.sampling.maxAngle;
    }

    private static boolean needsSlopeFix(DraftSegment segment, CatenaryConfig config) {
        List<DraftNode> nodes = segment.nodes;
        for (int i = 1; i < nodes.size(); i++) {
            DraftNode a = nodes.get(i - 1);
            DraftNode b = nodes.get(i);
            double horizontal = Math.hypot(b.x - a.x, b.z - a.z);
            double slope = horizontal > 1e-6 ? Math.abs(b.y - a.y) / horizontal * 100.0 : 0.0;
            if (slope > config.sampling.maxSlope) {
                return true;
            }
        }
        return false;
    }

    private static boolean needsRadiusFix(DraftSegment segment, CatenaryConfig config) {
        if (!config.checkbox.checkCurveRadius) {
            return false;
        }
        Metrics metrics = metricsOf(List.of(segment));
        return Double.isFinite(metrics.minRadius) && metrics.minRadius < config.profile.curveMinRadius;
    }

    private static void resampleSegmentPolyline(DraftSegment segment, CatenaryConfig config) {
        if (segment.nodes.size() < 2) {
            return;
        }
        double spacing = clamp(Math.min(config.sampling.spacing, config.sampling.maxInterval * 0.75), 0.5, 5.0);
        double total = polylineLength(segment.nodes);
        if (total < 1e-6) {
            return;
        }
        int steps = Math.max(1, (int) Math.ceil(total / spacing));
        long firstId = segment.nodes.get(0).id;
        long lastId = segment.nodes.get(segment.nodes.size() - 1).id;
        List<DraftNode> rebuilt = new ArrayList<>(steps + 1);
        for (int i = 0; i <= steps; i++) {
            double s = total * i / steps;
            PolylinePoint point = pointAtDistance(segment.nodes, s);
            DraftNode node = new DraftNode();
            if (i == 0) {
                node.id = firstId;
            } else if (i == steps) {
                node.id = lastId;
            } else {
                node.id = draft.nextId++;
            }
            node.x = point.x;
            node.y = point.y;
            node.z = point.z;
            double yaw = Math.toDegrees(Math.atan2(point.tangentX, point.tangentZ));
            node.yaw = snapYaw(Double.isNaN(yaw) ? 0.0 : yaw);
            node.pitch = 0.0;
            rebuilt.add(node);
        }
        segment.nodes = rebuilt;
    }

    private static void smoothSegmentPolyline(DraftSegment segment, int iterations) {
        List<DraftNode> nodes = segment.nodes;
        if (nodes.size() < 3) {
            return;
        }
        long firstId = nodes.get(0).id;
        long lastId = nodes.get(nodes.size() - 1).id;
        for (int iteration = 0; iteration < iterations; iteration++) {
            List<DraftNode> next = new ArrayList<>();
            DraftNode first = nodes.get(0).copy();
            first.id = firstId;
            next.add(first);
            for (int i = 0; i < nodes.size() - 1; i++) {
                DraftNode a = nodes.get(i);
                DraftNode b = nodes.get(i + 1);
                DraftNode q = new DraftNode();
                q.id = draft.nextId++;
                q.x = a.x * 0.75 + b.x * 0.25;
                q.y = a.y * 0.75 + b.y * 0.25;
                q.z = a.z * 0.75 + b.z * 0.25;
                q.yaw = a.yaw;
                q.pitch = 0.0;
                next.add(q);
                DraftNode r = new DraftNode();
                r.id = draft.nextId++;
                r.x = a.x * 0.25 + b.x * 0.75;
                r.y = a.y * 0.25 + b.y * 0.75;
                r.z = a.z * 0.25 + b.z * 0.75;
                r.yaw = a.yaw;
                r.pitch = 0.0;
                next.add(r);
            }
            DraftNode last = nodes.get(nodes.size() - 1).copy();
            last.id = lastId;
            next.add(last);
            nodes = next;
        }
        segment.nodes = nodes;
    }

    private static boolean flattenSegmentSlope(DraftSegment segment, CatenaryConfig config) {
        List<DraftNode> nodes = segment.nodes;
        if (nodes.size() < 2) {
            return false;
        }
        double totalHorizontal = 0.0;
        for (int i = 1; i < nodes.size(); i++) {
            totalHorizontal += Math.hypot(nodes.get(i).x - nodes.get(i - 1).x, nodes.get(i).z - nodes.get(i - 1).z);
        }
        if (totalHorizontal < 1e-6) {
            return false;
        }
        double dy = nodes.get(nodes.size() - 1).y - nodes.get(0).y;
        double maxDy = config.sampling.maxSlope / 100.0 * totalHorizontal * 0.98;
        if (Math.abs(dy) <= maxDy + 1e-9) {
            return false;
        }
        double y0 = nodes.get(0).y;
        double targetEndY = y0 + Math.signum(dy) * maxDy;
        double cumulative = 0.0;
        nodes.get(0).y = y0;
        for (int i = 1; i < nodes.size(); i++) {
            cumulative += Math.hypot(nodes.get(i).x - nodes.get(i - 1).x, nodes.get(i).z - nodes.get(i - 1).z);
            double t = cumulative / totalHorizontal;
            nodes.get(i).y = y0 + (targetEndY - y0) * t;
        }
        return true;
    }

    private static boolean shrinkSegmentCurve(DraftSegment segment, CatenaryConfig config) {
        GeometryMode mode = GeometryMode.fromKey(segment.geometryMode);
        if (mode == GeometryMode.STRAIGHT || Math.abs(segment.curveBulge) < 1e-4 || segment.nodes.size() < 2) {
            return false;
        }
        DraftNode first = segment.nodes.get(0);
        DraftNode last = segment.nodes.get(segment.nodes.size() - 1);
        double minRadius = Math.max(1.0, config.profile.curveMinRadius);
        boolean changed = false;
        for (int attempt = 0; attempt < 12 && Math.abs(segment.curveBulge) > 1e-3; attempt++) {
            Metrics metrics = metricsOf(List.of(segment));
            if (!Double.isFinite(metrics.minRadius) || metrics.minRadius >= minRadius) {
                return changed;
            }
            if (mode == GeometryMode.ARC) {
                double chord = Math.hypot(last.x - first.x, last.z - first.z);
                double maxBulge;
                if (minRadius > chord / 2.0) {
                    maxBulge = minRadius - Math.sqrt(Math.max(0.0, minRadius * minRadius - chord * chord / 4.0));
                } else {
                    maxBulge = chord / 2.0;
                }
                maxBulge = Math.max(0.05, maxBulge * 0.9);
                segment.curveBulge = Math.copySign(Math.min(Math.abs(segment.curveBulge), maxBulge),
                        segment.curveBulge);
            } else {
                segment.curveBulge *= 0.6;
            }
            regenerateSegmentGeometry(segment, false);
            changed = true;
        }
        return changed;
    }

    private static boolean nudgeSupportOutOfCollision(net.minecraft.world.BlockView world, DraftSegment segment,
                                                      int supportIndex) {
        List<Support> supports = layoutSupports(segment);
        if (supportIndex < 0 || supportIndex >= supports.size()) {
            return false;
        }
        Support support = supports.get(supportIndex);
        if (support.locked) {
            return false;
        }
        DraftSupportOverride existing = findOverride(segment, supportIndex);
        double baseX = existing == null ? 0.0 : existing.offsetX;
        double baseY = existing == null ? 0.0 : existing.offsetY;
        double baseZ = existing == null ? 0.0 : existing.offsetZ;
        double yawOffset = existing == null ? 0.0 : existing.yawOffset;
        double yawRad = Math.toRadians(support.yaw);
        double nx = -Math.cos(yawRad);
        double nz = Math.sin(yawRad);
        for (double distance = 1.0; distance <= 6.0; distance += 1.0) {
            for (int sign = 1; sign >= -1; sign -= 2) {
                double extraX = nx * distance * sign;
                double extraZ = nz * distance * sign;
                if (EditorCollision.checkSupport(world, support, extraX, extraZ) == null) {
                    return applySupportOverride(segment.id, supportIndex,
                            baseX + extraX, baseY, baseZ + extraZ, yawOffset, false);
                }
            }
        }
        return false;
    }

    private static String format(String pattern, Object... args) {
        return String.format(Locale.ROOT, pattern, args);
    }

    // ---------------------------------------------------------------------
    // 草稿编辑：段与节点
    // ---------------------------------------------------------------------

    public static long addSegment(String name) {
        recordHistory();
        DraftSegment segment = new DraftSegment();
        segment.id = draft.nextId++;
        segment.name = name == null ? "" : name;
        segment.styleId = getStyleId();
        segment.preset = segment.styleId;
        segment.color = colorForPreset(segment.preset);
        draft.segments.add(segment);
        markDirty();
        return segment.id;
    }

    public static final List<String> GROUP_NAMES = List.of("默认分组", "上行线", "下行线", "站场");

    public static String groupDisplayName(String group) {
        if (group == null || group.isEmpty()) {
            return tr("editor.mtr_catenary_tool.group_none");
        }
        return switch (group) {
            case "默认分组" -> tr("group.mtr_catenary_tool.default_group");
            case "上行线" -> tr("group.mtr_catenary_tool.up");
            case "下行线" -> tr("group.mtr_catenary_tool.down");
            case "站场" -> tr("group.mtr_catenary_tool.station");
            default -> group;
        };
    }

    public static int colorForPreset(String preset) {
        if (preset != null && preset.startsWith("style_")) {
            preset = styleTemplateOf(preset);
        }
        if ("double_track_double_arm".equals(preset)) {
            return 0xFFF59E0B;
        }
        if ("gantry".equals(preset)) {
            return 0xFFA78BFA;
        }
        if ("single_track_single_arm".equals(preset)) {
            return 0xFF38BDF8;
        }
        return 0xFF7DD3FC;
    }

    public static int colorOf(DraftSegment segment) {
        if (segment == null) {
            return 0xFF7DD3FC;
        }
        return segment.color == 0 ? colorForPreset(segment.preset != null && !segment.preset.isEmpty() ? segment.preset : segment.styleId) : segment.color;
    }

    /**
     * 两点间按当前预设与几何模式生成一条带颜色与样式的路径草稿（不改世界）。
     */
    public static long createPathSegment(double x1, double y1, double z1, double x2, double y2, double z2, String preset) {
        return createPathSegment(x1, y1, z1, x2, y2, z2, preset, geometryMode, geometryBulge, verticalCurve);
    }

    public static long createPathSegment(double x1, double y1, double z1, double x2, double y2, double z2,
                                         String preset, GeometryMode mode, double bulge, boolean verticalCurve) {
        if (!isFinite(x1, y1, z1, x2, y2, z2) || Math.hypot(x2 - x1, z2 - z1) < 0.25) {
            return -1L;
        }
        GeometryMode effectiveMode = mode == null ? GeometryMode.STRAIGHT : mode;
        List<PathPoint> points = buildGeometryPoints(x1, y1, z1, x2, y2, z2, effectiveMode, bulge,
                verticalCurve, CatenaryConfig.get());
        if (points.size() < 2) {
            return -1L;
        }
        String style = preset == null || !isStyleAvailable(preset) ? getStyleId() : preset;
        recordHistory();
        DraftSegment segment = new DraftSegment();
        segment.id = draft.nextId++;
        segment.name = styleName(style) + " #" + segment.id;
        segment.styleId = style;
        segment.preset = style;
        segment.group = "";
        segment.color = colorForPreset(style);
        segment.geometryMode = effectiveMode.key();
        segment.curveBulge = effectiveMode == GeometryMode.STRAIGHT ? 0.0 : bulge;
        segment.verticalCurve = verticalCurve;
        for (PathPoint point : points) {
            DraftNode node = new DraftNode();
            node.id = draft.nextId++;
            node.x = point.x;
            node.y = point.y;
            node.z = point.z;
            node.yaw = point.yaw;
            node.pitch = 0.0;
            segment.nodes.add(node);
        }
        draft.segments.add(segment);
        selectedSegmentIds.clear();
        selectedSegmentIds.add(segment.id);
        markDirty();
        return segment.id;
    }

    public static boolean setSegmentStyle(long segmentId, String styleId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || styleId == null || !isStyleAvailable(styleId)) {
            return false;
        }
        recordHistory();
        segment.styleId = styleId;
        segment.preset = styleId;
        segment.color = colorForPreset(styleId);
        markDirty();
        selectedSegmentIds.clear();
        selectedSegmentIds.add(segmentId);
        return true;
    }

    public static String cycleSegmentStyle(long segmentId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return null;
        }
        String current = segment.styleId == null || segment.styleId.isEmpty() ? getStyleId() : segment.styleId;
        List<String> styles = AssetLibrary.get().enabledStyleIds();
        int index = styles.indexOf(current);
        String next = styles.get((index + 1) % styles.size());
        return setSegmentStyle(segmentId, next) ? next : null;
    }

    public static boolean setSegmentGroup(long segmentId, String group) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return false;
        }
        recordHistory();
        segment.group = group == null ? "" : group;
        markDirty();
        selectedSegmentIds.clear();
        selectedSegmentIds.add(segmentId);
        return true;
    }

    public static String cycleSegmentGroup(long segmentId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return null;
        }
        String current = segment.group == null ? "" : segment.group;
        int index = GROUP_NAMES.indexOf(current);
        String next = index < 0 ? GROUP_NAMES.get(0) : (index + 1 >= GROUP_NAMES.size() ? "" : GROUP_NAMES.get(index + 1));
        return setSegmentGroup(segmentId, next) ? next : null;
    }

    public static int setSegmentsStyleForSelected(String styleId) {
        int changed = 0;
        if (!hasSelectedSegments() || styleId == null || !isStyleAvailable(styleId)) {
            return 0;
        }
        recordHistory();
        for (DraftSegment segment : selectedMutableSegments()) {
            segment.styleId = styleId;
            segment.preset = styleId;
            segment.color = colorForPreset(styleId);
            changed++;
        }
        if (changed > 0) {
            markDirty();
        }
        return changed;
    }

    public static boolean removeSegment(long segmentId) {
        int index = indexOfSegment(segmentId);
        if (index < 0) {
            return false;
        }
        recordHistory();
        draft.segments.remove(index);
        selectedSegmentIds.remove(segmentId);
        markDirty();
        return true;
    }

    public static long addNode(long segmentId, double x, double y, double z, double yaw, double pitch) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || !isFinite(x, y, z, yaw, pitch)) {
            return -1L;
        }
        recordHistory();
        DraftNode node = new DraftNode();
        node.id = draft.nextId++;
        node.x = x;
        node.y = y;
        node.z = z;
        node.yaw = yaw;
        node.pitch = pitch;
        segment.nodes.add(node);
        markDirty();
        return node.id;
    }

    public static long addNode(long segmentId, double x, double y, double z) {
        return addNode(segmentId, x, y, z, 0.0, 0.0);
    }

    public static boolean updateNode(long segmentId, long nodeId, double x, double y, double z,
                                     double yaw, double pitch) {
        if (!isFinite(x, y, z, yaw, pitch) || mutableNode(segmentId, nodeId) == null) {
            return false;
        }
        recordHistory();
        return updateNodeSilent(segmentId, nodeId, x, y, z, yaw, pitch);
    }

    public static boolean updateNodeSilent(long segmentId, long nodeId, double x, double y, double z,
                                           double yaw, double pitch) {
        DraftNode node = mutableNode(segmentId, nodeId);
        if (node == null || !isFinite(x, y, z, yaw, pitch)) {
            return false;
        }
        node.x = x;
        node.y = y;
        node.z = z;
        node.yaw = yaw;
        node.pitch = pitch;
        markDirty();
        return true;
    }

    public static boolean removeNode(long segmentId, long nodeId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return false;
        }
        int index = indexOfNode(segment, nodeId);
        if (index < 0) {
            return false;
        }
        recordHistory();
        segment.nodes.remove(index);
        markDirty();
        return true;
    }

    public static boolean translateAll(double dx, double dy, double dz) {
        if (draft.segments.isEmpty() || !isFinite(dx, dy, dz)) {
            return false;
        }
        recordHistory();
        for (DraftSegment segment : draft.segments) {
            translateNodes(segment, dx, dy, dz);
        }
        markDirty();
        return true;
    }

    public static boolean translateSegment(long segmentId, double dx, double dy, double dz) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null || !isFinite(dx, dy, dz)) {
            return false;
        }
        recordHistory();
        translateNodes(segment, dx, dy, dz);
        markDirty();
        return true;
    }

    public static boolean translateSelected(double dx, double dy, double dz) {
        if (!hasSelectedSegments() || !isFinite(dx, dy, dz)) {
            return false;
        }
        recordHistory();
        for (DraftSegment segment : selectedMutableSegments()) {
            translateNodes(segment, dx, dy, dz);
        }
        markDirty();
        return true;
    }

    public static boolean deleteSelected() {
        if (!hasSelectedSegments()) {
            return false;
        }
        recordHistory();
        draft.segments.removeIf(segment -> selectedSegmentIds.contains(segment.id));
        selectedSegmentIds.clear();
        markDirty();
        return true;
    }

    public static boolean discardDraft() {
        if (draft.segments.isEmpty() && selectedSegmentIds.isEmpty()) {
            return false;
        }
        recordHistory();
        draft.segments.clear();
        selectedSegmentIds.clear();
        markDirty();
        return true;
    }

    // ---------------------------------------------------------------------
    // 选区
    // ---------------------------------------------------------------------

    public static Set<Long> getSelectedSegmentIds() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(selectedSegmentIds));
    }

    public static List<DraftSegment> getSelectedSegments() {
        List<DraftSegment> result = new ArrayList<>();
        for (DraftSegment segment : draft.segments) {
            if (selectedSegmentIds.contains(segment.id)) {
                result.add(segment.copy());
            }
        }
        return result;
    }

    public static int getSelectedCount() {
        return selectedSegmentIds.size();
    }

    public static boolean isSelected(long segmentId) {
        return selectedSegmentIds.contains(segmentId);
    }

    public static boolean selectSegment(long segmentId) {
        if (mutableSegment(segmentId) == null) {
            return false;
        }
        selectedSegmentIds.clear();
        selectedSegmentIds.add(segmentId);
        return true;
    }

    public static boolean toggleSegmentSelection(long segmentId) {
        if (mutableSegment(segmentId) == null) {
            return false;
        }
        if (!selectedSegmentIds.remove(segmentId)) {
            selectedSegmentIds.add(segmentId);
        }
        return selectedSegmentIds.contains(segmentId);
    }

    public static int selectAll() {
        selectedSegmentIds.clear();
        for (DraftSegment segment : draft.segments) {
            selectedSegmentIds.add(segment.id);
        }
        return selectedSegmentIds.size();
    }

    public static boolean clearSelection() {
        if (selectedSegmentIds.isEmpty()) {
            return false;
        }
        selectedSegmentIds.clear();
        return true;
    }

    /**
     * 俯视 x/z 矩形框选，只要段内任一节点落在矩形内即选中该段。
     */
    public static int selectInBox(double minX, double maxX, double minZ, double maxZ, boolean additive) {
        double x1 = Math.min(minX, maxX);
        double x2 = Math.max(minX, maxX);
        double z1 = Math.min(minZ, maxZ);
        double z2 = Math.max(minZ, maxZ);
        if (!additive) {
            selectedSegmentIds.clear();
        }
        for (DraftSegment segment : draft.segments) {
            if (selectedSegmentIds.contains(segment.id)) {
                continue;
            }
            for (DraftNode node : segment.nodes) {
                if (node.x >= x1 && node.x <= x2 && node.z >= z1 && node.z <= z2) {
                    selectedSegmentIds.add(segment.id);
                    break;
                }
            }
        }
        return selectedSegmentIds.size();
    }

    // ---------------------------------------------------------------------
    // 复制 / 粘贴 / 镜像 / 旋转
    // ---------------------------------------------------------------------

    public static boolean copySelected() {
        if (!hasSelectedSegments()) {
            return false;
        }
        clipboard.clear();
        for (DraftSegment segment : selectedMutableSegments()) {
            clipboard.add(segment.copy());
        }
        return true;
    }

    public static boolean pasteClipboard(double dx, double dy, double dz) {
        if (clipboard.isEmpty() || !isFinite(dx, dy, dz)) {
            return false;
        }
        recordHistory();
        List<Long> pastedIds = new ArrayList<>();
        for (DraftSegment source : clipboard) {
            DraftSegment segment = new DraftSegment();
            segment.id = draft.nextId++;
            segment.name = source.name == null ? "" : source.name;
            segment.styleId = source.styleId;
            segment.preset = source.preset;
            segment.group = source.group;
            segment.color = source.color;
            segment.geometryMode = source.geometryMode;
            segment.curveBulge = source.curveBulge;
            segment.verticalCurve = source.verticalCurve;
            segment.forcedForm = source.forcedForm == null ? "" : source.forcedForm;
            segment.connectorsCustomized = source.connectorsCustomized;
            if (source.supportOverrides != null) {
                for (DraftSupportOverride override : source.supportOverrides) {
                    if (override != null) {
                        segment.supportOverrides.add(override.copy());
                    }
                }
            }
            if (source.connectors != null) {
                for (DraftConnector sourceConnector : source.connectors) {
                    if (sourceConnector == null) {
                        continue;
                    }
                    DraftConnector connector = sourceConnector.copy();
                    connector.id = draft.nextId++;
                    connector.x += dx;
                    connector.y += dy;
                    connector.z += dz;
                    segment.connectors.add(connector);
                }
            }
            for (DraftNode sourceNode : source.nodes) {
                DraftNode node = sourceNode.copy();
                node.id = draft.nextId++;
                node.x += dx;
                node.y += dy;
                node.z += dz;
                segment.nodes.add(node);
            }
            draft.segments.add(segment);
            pastedIds.add(segment.id);
        }
        selectedSegmentIds.clear();
        selectedSegmentIds.addAll(pastedIds);
        markDirty();
        return true;
    }

    public static boolean pasteClipboard() {
        return pasteClipboard(0.0, 0.0, 0.0);
    }

    public static boolean mirrorSelected(boolean flipX) {
        List<DraftSegment> segments = selectedMutableSegments();
        double cx = 0.0;
        double cz = 0.0;
        int count = 0;
        for (DraftSegment segment : segments) {
            for (DraftNode node : segment.nodes) {
                cx += node.x;
                cz += node.z;
                count++;
            }
        }
        if (count == 0) {
            return false;
        }
        cx /= count;
        cz /= count;
        recordHistory();
        for (DraftSegment segment : segments) {
            segment.curveBulge = -segment.curveBulge;
            for (DraftNode node : segment.nodes) {
                if (flipX) {
                    node.x = 2.0 * cx - node.x;
                    node.yaw = normalizeYaw(-node.yaw);
                } else {
                    node.z = 2.0 * cz - node.z;
                    node.yaw = normalizeYaw(180.0 - node.yaw);
                }
            }
            if (segment.connectors != null) {
                for (DraftConnector connector : segment.connectors) {
                    if (connector == null) {
                        continue;
                    }
                    if (flipX) {
                        connector.x = 2.0 * cx - connector.x;
                        connector.yaw = normalizeYaw(-connector.yaw);
                    } else {
                        connector.z = 2.0 * cz - connector.z;
                        connector.yaw = normalizeYaw(180.0 - connector.yaw);
                    }
                }
            }
        }
        markDirty();
        return true;
    }

    public static boolean rotateSelected(double degrees) {
        if (!isFinite(degrees) || degrees == 0.0) {
            return false;
        }
        List<DraftSegment> segments = selectedMutableSegments();
        double cx = 0.0;
        double cz = 0.0;
        int count = 0;
        for (DraftSegment segment : segments) {
            for (DraftNode node : segment.nodes) {
                cx += node.x;
                cz += node.z;
                count++;
            }
        }
        if (count == 0) {
            return false;
        }
        cx /= count;
        cz /= count;
        double radians = Math.toRadians(degrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        recordHistory();
        for (DraftSegment segment : segments) {
            for (DraftNode node : segment.nodes) {
                double dx = node.x - cx;
                double dz = node.z - cz;
                node.x = cx + dx * cos - dz * sin;
                node.z = cz + dx * sin + dz * cos;
                node.yaw = normalizeYaw(node.yaw - degrees);
            }
            if (segment.connectors != null) {
                for (DraftConnector connector : segment.connectors) {
                    if (connector == null) {
                        continue;
                    }
                    double dx = connector.x - cx;
                    double dz = connector.z - cz;
                    connector.x = cx + dx * cos - dz * sin;
                    connector.z = cz + dx * sin + dz * cos;
                    connector.yaw = normalizeYaw(connector.yaw - degrees);
                }
            }
        }
        markDirty();
        return true;
    }

    // ---------------------------------------------------------------------
    // 撤销 / 重做
    // ---------------------------------------------------------------------

    public static boolean undo() {
        if (undoStack.isEmpty()) {
            return false;
        }
        redoStack.add(draft.copy());
        draft.copyFrom(undoStack.remove(undoStack.size() - 1));
        pruneSelection();
        markDirty();
        return true;
    }

    public static boolean redo() {
        if (redoStack.isEmpty()) {
            return false;
        }
        undoStack.add(draft.copy());
        draft.copyFrom(redoStack.remove(redoStack.size() - 1));
        pruneSelection();
        markDirty();
        return true;
    }

    public static void clearHistory() {
        undoStack.clear();
        redoStack.clear();
    }

    public static void pushHistory() {
        recordHistory();
    }

    private static double clamp(double value, double min, double max) {
        if (min > max) {
            double temp = min;
            min = max;
            max = temp;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static void recordHistory() {
        int limit = undoLimit();
        while (undoStack.size() >= limit) {
            undoStack.remove(0);
        }
        undoStack.add(draft.copy());
        redoStack.clear();
    }

    private static int undoLimit() {
        int limit = 50;
        CatenaryConfig config = CatenaryConfig.get();
        if (config != null && config.preview != null) {
            limit = config.preview.undoLimit;
        }
        return Math.max(5, Math.min(200, limit));
    }

    private static void pruneSelection() {
        selectedSegmentIds.removeIf(id -> mutableSegment(id) == null);
    }

    private static boolean hasSelectedSegments() {
        for (DraftSegment segment : draft.segments) {
            if (selectedSegmentIds.contains(segment.id)) {
                return true;
            }
        }
        return false;
    }

    private static List<DraftSegment> selectedMutableSegments() {
        List<DraftSegment> result = new ArrayList<>();
        for (DraftSegment segment : draft.segments) {
            if (selectedSegmentIds.contains(segment.id)) {
                result.add(segment);
            }
        }
        return result;
    }

    // ---------------------------------------------------------------------
    // 草稿文件持久化
    // ---------------------------------------------------------------------

    public static Path draftPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(DRAFT_FILE_NAME);
    }

    public static boolean hasSavedDraft() {
        return Files.isRegularFile(draftPath());
    }

    public static boolean saveDraft() {
        Path path = draftPath();
        try {
            Files.createDirectories(path.getParent());
            DraftFile file = new DraftFile();
            file.draft = draft.copy();
            file.selectedSegmentIds = new ArrayList<>(selectedSegmentIds);
            Files.writeString(path, GSON.toJson(file), StandardCharsets.UTF_8);
            dirty = false;
            return true;
        } catch (IOException e) {
            MtrCatenaryTool.LOGGER.warn("Failed to save draft: {}", e.getMessage());
            return false;
        }
    }

    /**
     * 从配置目录恢复上次保存的草稿，恢复操作可通过撤销回退。
     */
    public static boolean restoreSavedDraft() {
        Path path = draftPath();
        if (!Files.isRegularFile(path)) {
            return false;
        }
        try {
            String json = Files.readString(path, StandardCharsets.UTF_8);
            DraftFile file = GSON.fromJson(json, DraftFile.class);
            if (file == null || file.draft == null) {
                return false;
            }
            DraftState loaded = file.draft;
            loaded.normalize();
            recordHistory();
            draft.copyFrom(loaded);
            revision++;
            selectedSegmentIds.clear();
            if (file.selectedSegmentIds != null) {
                for (Long id : file.selectedSegmentIds) {
                    if (id != null && mutableSegment(id) != null) {
                        selectedSegmentIds.add(id);
                    }
                }
            }
            dirty = false;
            return true;
        } catch (Exception e) {
            MtrCatenaryTool.LOGGER.warn("Failed to restore draft: {}", e.getMessage());
            return false;
        }
    }

    // ---------------------------------------------------------------------
    // 内部模型
    // ---------------------------------------------------------------------

    private static int indexOfSegment(long segmentId) {
        for (int i = 0; i < draft.segments.size(); i++) {
            if (draft.segments.get(i).id == segmentId) {
                return i;
            }
        }
        return -1;
    }

    private static DraftSegment mutableSegment(long segmentId) {
        int index = indexOfSegment(segmentId);
        return index < 0 ? null : draft.segments.get(index);
    }

    private static int indexOfNode(DraftSegment segment, long nodeId) {
        for (int i = 0; i < segment.nodes.size(); i++) {
            if (segment.nodes.get(i).id == nodeId) {
                return i;
            }
        }
        return -1;
    }

    private static DraftNode mutableNode(long segmentId, long nodeId) {
        DraftSegment segment = mutableSegment(segmentId);
        if (segment == null) {
            return null;
        }
        int index = indexOfNode(segment, nodeId);
        return index < 0 ? null : segment.nodes.get(index);
    }

    private static void translateNodes(DraftSegment segment, double dx, double dy, double dz) {
        for (DraftNode node : segment.nodes) {
            node.x += dx;
            node.y += dy;
            node.z += dz;
        }
        if (segment.connectors != null) {
            for (DraftConnector connector : segment.connectors) {
                if (connector != null) {
                    connector.x += dx;
                    connector.y += dy;
                    connector.z += dz;
                }
            }
        }
    }

    private static boolean isFinite(double... values) {
        for (double value : values) {
            if (!Double.isFinite(value)) {
                return false;
            }
        }
        return true;
    }

    private static double normalizeYaw(double yaw) {
        double value = yaw % 360.0;
        if (value <= -180.0) {
            value += 360.0;
        } else if (value > 180.0) {
            value -= 360.0;
        }
        return value == 0.0 ? 0.0 : value;
    }

    public static final class DraftNode {
        public long id;
        public double x;
        public double y;
        public double z;
        public double yaw;
        public double pitch;

        public DraftNode copy() {
            DraftNode copy = new DraftNode();
            copy.id = id;
            copy.x = x;
            copy.y = y;
            copy.z = z;
            copy.yaw = yaw;
            copy.pitch = pitch;
            return copy;
        }
    }

    public static final class DraftSupportOverride {
        public int index;
        public double offsetX;
        public double offsetY;
        public double offsetZ;
        public double yawOffset;
        public boolean locked;

        public DraftSupportOverride copy() {
            DraftSupportOverride copy = new DraftSupportOverride();
            copy.index = index;
            copy.offsetX = offsetX;
            copy.offsetY = offsetY;
            copy.offsetZ = offsetZ;
            copy.yawOffset = yawOffset;
            copy.locked = locked;
            return copy;
        }
    }

    public static final class DraftConnector {
        public long id;
        public double x;
        public double y;
        public double z;
        public double yaw;

        public DraftConnector copy() {
            DraftConnector copy = new DraftConnector();
            copy.id = id;
            copy.x = x;
            copy.y = y;
            copy.z = z;
            copy.yaw = yaw;
            return copy;
        }
    }

    public static final class DraftSegment {
        public long id;
        public String name = "";
        public String styleId = "";
        public String preset = "";
        public String group = "";
        public int color = 0;
        public String geometryMode = "straight";
        public double curveBulge = 0.0;
        public boolean verticalCurve = false;
        public String forcedForm = "";
        public boolean connectorsCustomized = false;
        public List<DraftNode> nodes = new ArrayList<>();
        public List<DraftSupportOverride> supportOverrides = new ArrayList<>();
        public List<DraftConnector> connectors = new ArrayList<>();

        public DraftSegment copy() {
            DraftSegment copy = new DraftSegment();
            copy.id = id;
            copy.name = name == null ? "" : name;
            copy.styleId = styleId;
            copy.preset = preset;
            copy.group = group;
            copy.color = color;
            copy.geometryMode = geometryMode == null ? "straight" : geometryMode;
            copy.curveBulge = curveBulge;
            copy.verticalCurve = verticalCurve;
            copy.forcedForm = forcedForm == null ? "" : forcedForm;
            copy.connectorsCustomized = connectorsCustomized;
            copy.nodes = new ArrayList<>(nodes.size());
            for (DraftNode node : nodes) {
                copy.nodes.add(node.copy());
            }
            if (supportOverrides != null) {
                copy.supportOverrides = new ArrayList<>(supportOverrides.size());
                for (DraftSupportOverride override : supportOverrides) {
                    if (override != null) {
                        copy.supportOverrides.add(override.copy());
                    }
                }
            }
            if (connectors != null) {
                copy.connectors = new ArrayList<>(connectors.size());
                for (DraftConnector connector : connectors) {
                    if (connector != null) {
                        copy.connectors.add(connector.copy());
                    }
                }
            }
            return copy;
        }
    }

    public static final class DraftState {
        public long nextId = 1;
        public List<DraftSegment> segments = new ArrayList<>();

        public DraftState copy() {
            DraftState copy = new DraftState();
            copy.nextId = nextId;
            copy.segments = new ArrayList<>(segments.size());
            for (DraftSegment segment : segments) {
                copy.segments.add(segment.copy());
            }
            return copy;
        }

        public void copyFrom(DraftState source) {
            nextId = source.nextId;
            segments = new ArrayList<>(source.segments.size());
            for (DraftSegment segment : source.segments) {
                segments.add(segment.copy());
            }
        }

        public void normalize() {
            if (segments == null) {
                segments = new ArrayList<>();
            }
            Set<Long> usedIds = new HashSet<>();
            long autoId = Math.max(1L, nextId);
            List<DraftSegment> cleaned = new ArrayList<>();
            for (DraftSegment segment : segments) {
                if (segment == null) {
                    continue;
                }
                if (segment.id <= 0 || !usedIds.add(segment.id)) {
                    while (usedIds.contains(autoId)) {
                        autoId++;
                    }
                    segment.id = autoId;
                    usedIds.add(autoId);
                    autoId++;
                }
                if (segment.name == null) {
                    segment.name = "";
                }
                if (segment.styleId == null) {
                    segment.styleId = "";
                }
                if (segment.preset == null) {
                    segment.preset = "";
                }
                if (segment.group == null) {
                    segment.group = "";
                }
                if (segment.styleId.isEmpty() && !segment.preset.isEmpty()) {
                    segment.styleId = segment.preset;
                }
                if (segment.color == 0) {
                    segment.color = colorForPreset(segment.preset.isEmpty() ? segment.styleId : segment.preset);
                }
                if (segment.geometryMode == null || segment.geometryMode.isEmpty()) {
                    segment.geometryMode = GeometryMode.STRAIGHT.key();
                }
                if (!Double.isFinite(segment.curveBulge)) {
                    segment.curveBulge = 0.0;
                }
                if (segment.forcedForm == null || !SupportRules.isValidForm(segment.forcedForm)) {
                    segment.forcedForm = "";
                }
                if (segment.connectors == null) {
                    segment.connectors = new ArrayList<>();
                }
                List<DraftConnector> cleanedConnectors = new ArrayList<>();
                for (DraftConnector connector : segment.connectors) {
                    if (connector == null) {
                        continue;
                    }
                    if (connector.id <= 0 || !usedIds.add(connector.id)) {
                        while (usedIds.contains(autoId)) {
                            autoId++;
                        }
                        connector.id = autoId;
                        usedIds.add(autoId);
                        autoId++;
                    }
                    if (!isFinite(connector.x, connector.y, connector.z, connector.yaw)) {
                        connector.x = Double.isFinite(connector.x) ? connector.x : 0.0;
                        connector.y = Double.isFinite(connector.y) ? connector.y : 0.0;
                        connector.z = Double.isFinite(connector.z) ? connector.z : 0.0;
                        connector.yaw = Double.isFinite(connector.yaw) ? normalizeYaw(connector.yaw) : 0.0;
                    }
                    cleanedConnectors.add(connector);
                }
                segment.connectors = cleanedConnectors;
                if (segment.nodes == null) {
                    segment.nodes = new ArrayList<>();
                }
                List<DraftNode> cleanedNodes = new ArrayList<>();
                for (DraftNode node : segment.nodes) {
                    if (node == null) {
                        continue;
                    }
                    if (node.id <= 0 || !usedIds.add(node.id)) {
                        while (usedIds.contains(autoId)) {
                            autoId++;
                        }
                        node.id = autoId;
                        usedIds.add(autoId);
                        autoId++;
                    }
                    if (!isFinite(node.x, node.y, node.z, node.yaw, node.pitch)) {
                        node.x = Double.isFinite(node.x) ? node.x : 0.0;
                        node.y = Double.isFinite(node.y) ? node.y : 0.0;
                        node.z = Double.isFinite(node.z) ? node.z : 0.0;
                        node.yaw = Double.isFinite(node.yaw) ? normalizeYaw(node.yaw) : 0.0;
                        node.pitch = Double.isFinite(node.pitch) ? node.pitch : 0.0;
                    }
                    cleanedNodes.add(node);
                }
                segment.nodes = cleanedNodes;
                if (segment.supportOverrides == null) {
                    segment.supportOverrides = new ArrayList<>();
                }
                List<DraftSupportOverride> cleanedOverrides = new ArrayList<>();
                Set<Integer> overrideIndexes = new HashSet<>();
                for (DraftSupportOverride override : segment.supportOverrides) {
                    if (override == null || override.index < 0 || !overrideIndexes.add(override.index)) {
                        continue;
                    }
                    override.offsetX = Double.isFinite(override.offsetX) ? override.offsetX : 0.0;
                    override.offsetY = Double.isFinite(override.offsetY) ? override.offsetY : 0.0;
                    override.offsetZ = Double.isFinite(override.offsetZ) ? override.offsetZ : 0.0;
                    override.yawOffset = Double.isFinite(override.yawOffset)
                            ? normalizeYaw(override.yawOffset) : 0.0;
                    cleanedOverrides.add(override);
                }
                segment.supportOverrides = cleanedOverrides;
                cleaned.add(segment);
            }
            segments = cleaned;
            long maxId = 0L;
            for (Long id : usedIds) {
                if (id > maxId) {
                    maxId = id;
                }
            }
            nextId = Math.max(Math.max(1L, autoId), maxId + 1L);
        }
    }

    public static final class DraftFile {
        public int version = DRAFT_FILE_VERSION;
        public DraftState draft;
        public List<Long> selectedSegmentIds = new ArrayList<>();
    }
}