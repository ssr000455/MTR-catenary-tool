package org.mtr.catenarytool.generation;

import net.minecraft.world.BlockView;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 纯数据规划器：按草稿中心线、支撑间距与 MSD 部件映射生成待放置方块清单。
 * 客户端用于 2D/3D 预览，服务端用于施工执行，保证双方结果一致。
 */
public final class GenerationPlanner {

    private static final List<String> STYLES = List.of(
            "single_track_single_arm", "double_track_double_arm", "gantry");

    private GenerationPlanner() {
    }

    public static List<PlacementSpec> build(GenerationRequest request) {
        return build(request, null);
    }

    public static List<PlacementSpec> build(GenerationRequest request, BlockView world) {
        List<PlacementSpec> result = new ArrayList<>();
        if (request == null || request.segments == null || request.profile == null) {
            return result;
        }
        String mode = request.mode == null ? "all" : request.mode;
        boolean placeSupports = "all".equals(mode) || "supports".equals(mode);
        boolean placeNodes = "all".equals(mode) || "nodes".equals(mode);
        if (!placeSupports && !placeNodes) {
            return result;
        }
        GenerationRequest.ProfileSpec profile = request.profile;
        Map<String, PlacementSpec> unique = new LinkedHashMap<>();
        for (GenerationRequest.SegmentSpec segment : request.segments) {
            if (segment == null || segment.nodes == null || segment.nodes.size() < 2) {
                continue;
            }
            List<GenerationRequest.NodeSpec> nodes = segment.nodes;
            double total = polylineLength(nodes);
            if (total <= 1e-6) {
                continue;
            }
            String style = segment.styleTemplate != null && STYLES.contains(segment.styleTemplate)
                    ? segment.styleTemplate
                    : segment.styleId != null && STYLES.contains(segment.styleId)
                    ? segment.styleId
                    : segment.preset != null && STYLES.contains(segment.preset)
                    ? segment.preset
                    : STYLES.contains(profile.template) ? profile.template : STYLES.get(0);
            Map<String, GenerationRequest.PartSpec> partsMap = segment.parts != null && !segment.parts.isEmpty()
                    ? segment.parts : request.parts;
            String styleKind = SupportRules.styleKind(style);
            GenerationRequest.PartSpec armPart = part(partsMap, styleKind);
            GenerationRequest.PartSpec polePart = part(partsMap, "pole");
            GenerationRequest.PartSpec nodePart = part(partsMap, "node");
            String poleBlock = primaryBlock(polePart);
            String nodeBlock = primaryBlock(nodePart);

            double staggerMagnitude = profile.stagger;
            double poleOffset = profile.poleOffset;
            double heightMin = Double.NEGATIVE_INFINITY;
            double heightMax = Double.POSITIVE_INFINITY;
            if (armPart != null) {
                double minHeight = Math.min(armPart.minHeight, armPart.maxHeight);
                double maxHeight = Math.max(armPart.minHeight, armPart.maxHeight);
                heightMin = Math.max(heightMin, minHeight);
                heightMax = Math.min(heightMax, maxHeight);
                double minSide = Math.min(armPart.minSideOffset, armPart.maxSideOffset);
                double maxSide = Math.max(armPart.minSideOffset, armPart.maxSideOffset);
                staggerMagnitude = maxSide <= 0.0 ? 0.0 : clamp(staggerMagnitude, Math.max(0.0, minSide), maxSide);
            }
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
            List<Double> positions = supportPositions(nodes, total, profile, baseSpacing);
            double[] firstAnchor = null;
            double[] lastAnchor = null;
            int lastIndex = positions.size() - 1;
            for (int i = 0; i < positions.size(); i++) {
                double at = positions.get(i);
                Point point = pointAtDistance(nodes, at);
                double yaw = snapYaw(Math.toDegrees(Math.atan2(point.tangentX, point.tangentZ)),
                        profile.snapAngle);
                double stagger = staggerMagnitude * (i % 2 == 0 ? 1.0 : -1.0);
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
                GenerationRequest.OverrideSpec override = findOverride(segment, i);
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
                double[] anchorInfo = new double[]{anchorX, anchorY, anchorZ,
                        point.tangentX, point.tangentZ, yaw};
                if (i == 0) {
                    firstAnchor = anchorInfo;
                }
                if (i == lastIndex) {
                    lastAnchor = anchorInfo;
                }
                SupportSiteInspector.Site site = SupportSiteInspector.inspect(world, centerX, centerY, centerZ,
                        poleX, poleZ, height, point.tangentX, point.tangentZ);
                SupportEnvironment environment = site.environment;
                String effectiveKind = SupportRules.resolveKind(styleKind, segment.forcedForm,
                        environment, site.platformNear);
                boolean poleRequired = SupportRules.poleRequired(environment);
                if (site.turnoutNear) {
                    continue;
                }
                GenerationRequest.PartSpec effectiveArmPart = part(partsMap, effectiveKind);
                String effectiveArmBlock = primaryBlock(effectiveArmPart);
                if (placeSupports) {
                    if (poleRequired && polePart != null && !poleBlock.isEmpty()) {
                        addUnique(unique, new PlacementSpec(floor(poleX), floor(centerY), floor(poleZ),
                                poleBlock, "pole", "pole",
                                normalizeYaw(yaw + polePart.yawOffset), segment.id, i));
                    }
                    if (effectiveArmPart != null && !effectiveArmBlock.isEmpty()) {
                        addUnique(unique, new PlacementSpec(floor(poleX), floor(centerY + height), floor(poleZ),
                                effectiveArmBlock, effectiveKind, effectiveKind,
                                normalizeYaw(yaw + effectiveArmPart.yawOffset), segment.id, i));
                    }
                }
                if (placeNodes && !segment.connectorsCustomized && nodePart != null && !nodeBlock.isEmpty()) {
                    addUnique(unique, new PlacementSpec(
                            floor(anchorX + nodePart.anchorX),
                            floor(anchorY + nodePart.anchorY),
                            floor(anchorZ + nodePart.anchorZ),
                            nodeBlock, "node", "node",
                            normalizeYaw(yaw + nodePart.yawOffset), segment.id, i));
                }
            }
            if (placeNodes && nodePart != null && !nodeBlock.isEmpty()) {
                double rope = Math.max(0.0, profile.anchorRopeLength);
                if (firstAnchor != null) {
                    addUnique(unique, new PlacementSpec(
                            floor(firstAnchor[0] - firstAnchor[3] * rope),
                            floor(firstAnchor[1] + nodePart.anchorY),
                            floor(firstAnchor[2] - firstAnchor[4] * rope),
                            nodeBlock, "anchor", "anchor",
                            normalizeYaw(firstAnchor[5] + nodePart.yawOffset), segment.id, 0));
                }
                if (lastAnchor != null) {
                    addUnique(unique, new PlacementSpec(
                            floor(lastAnchor[0] + lastAnchor[3] * rope),
                            floor(lastAnchor[1] + nodePart.anchorY),
                            floor(lastAnchor[2] + lastAnchor[4] * rope),
                            nodeBlock, "anchor", "anchor",
                            normalizeYaw(lastAnchor[5] + nodePart.yawOffset), segment.id, lastIndex));
                }
                double sectionLength = profile.sectionLength;
                if (!Double.isFinite(sectionLength) || sectionLength < 100.0) {
                    sectionLength = 500.0;
                }
                int sectionIndex = 0;
                for (double s = sectionLength; s < total - 1e-3; s += sectionLength) {
                    Point point = pointAtDistance(nodes, s);
                    double sectionYaw = snapYaw(Math.toDegrees(Math.atan2(point.tangentX, point.tangentZ)),
                            profile.snapAngle);
                    addUnique(unique, new PlacementSpec(
                            floor(point.x + nodePart.anchorX),
                            floor(point.y + height + nodePart.anchorY),
                            floor(point.z + nodePart.anchorZ),
                            nodeBlock, "section", "section",
                            normalizeYaw(sectionYaw + nodePart.yawOffset), segment.id, sectionIndex));
                    double jnx = -point.tangentZ;
                    double jnz = point.tangentX;
                    addUnique(unique, new PlacementSpec(
                            floor(point.x + jnx + nodePart.anchorX),
                            floor(point.y + height + nodePart.anchorY),
                            floor(point.z + jnz + nodePart.anchorZ),
                            nodeBlock, "jumper", "jumper",
                            normalizeYaw(sectionYaw + nodePart.yawOffset), segment.id, sectionIndex));
                    sectionIndex++;
                }
            }
            if (placeNodes && segment.connectorsCustomized && segment.connectors != null
                    && nodePart != null && !nodeBlock.isEmpty()) {
                for (int ci = 0; ci < segment.connectors.size(); ci++) {
                    GenerationRequest.ConnectorSpec connector = segment.connectors.get(ci);
                    if (connector == null) {
                        continue;
                    }
                    addUnique(unique, new PlacementSpec(floor(connector.x), floor(connector.y), floor(connector.z),
                            nodeBlock, "node", "node", normalizeYaw(connector.yaw), segment.id, ci));
                }
            }
        }
        result.addAll(unique.values());
        return result;
    }

    private static List<Double> supportPositions(List<GenerationRequest.NodeSpec> nodes, double total,
                                                 GenerationRequest.ProfileSpec profile, double baseSpacing) {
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
        return positions;
    }

    private static GenerationRequest.PartSpec part(Map<String, GenerationRequest.PartSpec> parts, String id) {
        if (parts == null) {
            return null;
        }
        return parts.get(id);
    }

    private static String primaryBlock(GenerationRequest.PartSpec part) {
        if (part == null || part.blockIds == null || part.blockIds.isEmpty()) {
            return "";
        }
        for (String id : part.blockIds) {
            if (id != null && !id.trim().isEmpty()) {
                return id.trim();
            }
        }
        return "";
    }

    private static GenerationRequest.OverrideSpec findOverride(GenerationRequest.SegmentSpec segment, int index) {
        if (segment.overrides == null) {
            return null;
        }
        for (GenerationRequest.OverrideSpec override : segment.overrides) {
            if (override != null && override.index == index) {
                return override;
            }
        }
        return null;
    }

    private static void addUnique(Map<String, PlacementSpec> map, PlacementSpec placement) {
        map.putIfAbsent(placement.positionKey(), placement);
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }

    private static double snapYaw(double yaw, int step) {
        if (step <= 0) {
            return normalizeYaw(yaw);
        }
        return normalizeYaw(Math.round(yaw / step) * (double) step);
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

    private static double clamp(double value, double min, double max) {
        if (min > max) {
            double temp = min;
            min = max;
            max = temp;
        }
        return Math.max(min, Math.min(max, value));
    }

    private static final class Point {
        double x;
        double y;
        double z;
        double tangentX = 1.0;
        double tangentZ;
    }

    private static double polylineLength(List<GenerationRequest.NodeSpec> nodes) {
        double total = 0.0;
        for (int i = 1; i < nodes.size(); i++) {
            GenerationRequest.NodeSpec a = nodes.get(i - 1);
            GenerationRequest.NodeSpec b = nodes.get(i);
            total += Math.hypot(b.x - a.x, b.z - a.z);
        }
        return total;
    }

    private static Point pointAtDistance(List<GenerationRequest.NodeSpec> nodes, double distance) {
        Point point = new Point();
        double remaining = Math.max(0.0, distance);
        for (int i = 1; i < nodes.size(); i++) {
            GenerationRequest.NodeSpec a = nodes.get(i - 1);
            GenerationRequest.NodeSpec b = nodes.get(i);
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
                return point;
            }
            remaining -= len;
        }
        GenerationRequest.NodeSpec last = nodes.get(nodes.size() - 1);
        point.x = last.x;
        point.y = last.y;
        point.z = last.z;
        return point;
    }

    private static double curvatureRadiusAt(List<GenerationRequest.NodeSpec> nodes, double total, double s) {
        if (nodes.size() < 3 || total <= 1e-6) {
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
        Point p0 = pointAtDistance(nodes, s0);
        Point p1 = pointAtDistance(nodes, s);
        Point p2 = pointAtDistance(nodes, s2);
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
}
