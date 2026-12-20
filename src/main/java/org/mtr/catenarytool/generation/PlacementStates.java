package org.mtr.catenarytool.generation;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;

/**
 * 方块状态解析工具：客户端 ghost 预览与服务端施工共用，保证朝向与属性一致。
 */
public final class PlacementStates {

    private PlacementStates() {
    }

    public static BlockState resolve(String blockId, double yaw) {
        BlockState state = resolveBlockId(blockId);
        if (state == null) {
            return null;
        }
        Direction facing = Direction.fromRotation(-yaw);
        if (state.contains(Properties.HORIZONTAL_FACING)) {
            state = state.with(Properties.HORIZONTAL_FACING, facing);
        } else if (state.contains(Properties.FACING)) {
            state = state.with(Properties.FACING, facing);
        }
        for (Property<?> property : new ArrayList<>(state.getProperties())) {
            if ("is_connected".equals(property.getName()) && property instanceof BooleanProperty booleanProperty) {
                state = state.with(booleanProperty, false);
            }
        }
        return state;
    }

    public static BlockState resolveBlockId(String blockId) {
        Identifier id = Identifier.tryParse(blockId == null ? "" : blockId);
        if (id == null || !Registries.BLOCK.containsId(id)) {
            return null;
        }
        Block block = Registries.BLOCK.get(id);
        return block.getDefaultState();
    }
}
