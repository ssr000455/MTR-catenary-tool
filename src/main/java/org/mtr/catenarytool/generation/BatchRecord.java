package org.mtr.catenarytool.generation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 施工批次记录：保存每个方块的放置结果与原方块，用于整体撤销回滚。
 */
public final class BatchRecord {
    public long id;
    public String player = "";
    public long createdAt;
    public String dimension = "minecraft:overworld";
    public String mode = "all";
    public String status = "completed";
    public int total;
    public int placed;
    public int skipped;
    public List<BlockChange> changes = new ArrayList<>();

    public static final class BlockChange {
        public int x;
        public int y;
        public int z;
        public String blockId = "";
        public String previousBlockId = "minecraft:air";
        public Map<String, String> previousProperties = new LinkedHashMap<>();
        public String previousBlockEntity = "";
    }
}
