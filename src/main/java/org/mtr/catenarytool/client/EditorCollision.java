package org.mtr.catenarytool.client;

import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldView;
import org.mtr.catenarytool.MtrCatenaryTool;

import java.util.ArrayList;
import java.util.List;

/**
 * 编辑器碰撞检测：检查支撑柱体、横臂与挂点是否与非可替换方块重叠。
 */
public final class EditorCollision {

    public static final class Hit {
        public final long segmentId;
        public final int supportIndex;
        public final int x;
        public final int y;
        public final int z;
        public final String blockName;

        Hit(long segmentId, int supportIndex, int x, int y, int z, String blockName) {
            this.segmentId = segmentId;
            this.supportIndex = supportIndex;
            this.x = x;
            this.y = y;
            this.z = z;
            this.blockName = blockName;
        }
    }

    private EditorCollision() {
    }

    public static List<Hit> check(BlockView world, List<EditorState.DraftSegment> segments) {
        List<Hit> hits = new ArrayList<>();
        if (world == null || segments == null) {
            return hits;
        }
        for (EditorState.DraftSegment segment : segments) {
            if (segment == null) {
                continue;
            }
            for (EditorState.Support support : EditorState.layoutSupports(segment)) {
                Hit hit = checkSupport(world, support, 0.0, 0.0);
                if (hit != null) {
                    hits.add(hit);
                }
            }
        }
        return hits;
    }

    public static Hit checkSupport(BlockView world, EditorState.Support support, double extraX, double extraZ) {
        if (world == null || support == null || support.avoided) {
            return null;
        }
        if (support.poleRequired) {
            int poleX = floor(support.poleX + extraX);
            int poleZ = floor(support.poleZ + extraZ);
            int baseY = floor(support.centerY);
            int topY = floor(support.centerY + Math.max(1.0, support.height));
            for (int y = baseY + 1; y <= topY; y++) {
                Hit hit = checkBlock(world, support, poleX, y, poleZ);
                if (hit != null) {
                    return hit;
                }
            }
        }
        int anchorX = floor(support.anchorX + extraX);
        int anchorY = floor(support.anchorY);
        int anchorZ = floor(support.anchorZ + extraZ);
        return checkBlock(world, support, anchorX, anchorY, anchorZ);
    }

    private static Hit checkBlock(BlockView world, EditorState.Support support, int x, int y, int z) {
        if (world.isOutOfHeightLimit(y)) {
            return null;
        }
        if (world instanceof WorldView view && !view.isChunkLoaded(x >> 4, z >> 4)) {
            return null;
        }
        BlockState state = world.getBlockState(new BlockPos(x, y, z));
        if (state.isAir() || state.isReplaceable() || state.isLiquid()) {
            return null;
        }
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        if ("msd".equals(id.getNamespace()) || MtrCatenaryTool.MOD_ID.equals(id.getNamespace())) {
            return null;
        }
        return new Hit(support.segmentId, support.index, x, y, z, state.getBlock().getName().getString());
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
