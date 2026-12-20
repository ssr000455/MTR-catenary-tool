package org.mtr.catenarytool.generation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 客户端发送给服务端的生成请求。包含草稿几何、当前预设与 MSD 映射的纯数据副本。
 */
public final class GenerationRequest {

    public String dimension = "minecraft:overworld";
    public String mode = "all";
    public boolean selectedOnly;
    public ProfileSpec profile = new ProfileSpec();
    public Map<String, PartSpec> parts = new LinkedHashMap<>();
    public List<SegmentSpec> segments = new ArrayList<>();

    public static final class SegmentSpec {
        public long id;
        public String name = "";
        public String styleId = "";
        public String preset = "";
        public String styleTemplate = "";
        public String forcedForm = "";
        public boolean connectorsCustomized;
        public List<NodeSpec> nodes = new ArrayList<>();
        public List<OverrideSpec> overrides = new ArrayList<>();
        public List<ConnectorSpec> connectors = new ArrayList<>();
        public Map<String, PartSpec> parts = new LinkedHashMap<>();
    }

    public static final class ConnectorSpec {
        public double x;
        public double y;
        public double z;
        public double yaw;
    }

    public static final class NodeSpec {
        public double x;
        public double y;
        public double z;
        public double yaw;
        public double pitch;
    }

    public static final class OverrideSpec {
        public int index;
        public double offsetX;
        public double offsetY;
        public double offsetZ;
        public double yawOffset;
        public boolean locked;
    }

    public static final class ProfileSpec {
        public String template = "single_track_single_arm";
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
    }

    public static final class PartSpec {
        public String id;
        public List<String> blockIds = new ArrayList<>();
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
    }
}
