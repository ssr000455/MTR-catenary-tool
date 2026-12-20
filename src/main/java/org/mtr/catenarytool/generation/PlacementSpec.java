package org.mtr.catenarytool.generation;

/**
 * 单个待放置的 MSD 方块。坐标与 yaw 在客户端规划，服务端执行时再次解析方块状态。
 */
public final class PlacementSpec {
    public int x;
    public int y;
    public int z;
    public String blockId = "";
    public String partId = "";
    public String kind = "";
    public double yaw;
    public long segmentId;
    public int supportIndex;

    public PlacementSpec() {
    }

    public PlacementSpec(int x, int y, int z, String blockId, String partId, String kind,
                         double yaw, long segmentId, int supportIndex) {
        this.x = x;
        this.y = y;
        this.z = z;
        this.blockId = blockId;
        this.partId = partId;
        this.kind = kind;
        this.yaw = yaw;
        this.segmentId = segmentId;
        this.supportIndex = supportIndex;
    }

    public String positionKey() {
        return x + "," + y + "," + z;
    }
}
