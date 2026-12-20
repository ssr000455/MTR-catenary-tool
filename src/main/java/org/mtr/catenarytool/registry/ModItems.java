package org.mtr.catenarytool.registry;

import net.minecraft.item.Item;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import org.mtr.catenarytool.MtrCatenaryTool;
import org.mtr.catenarytool.item.CatenaryToolItem;

public final class ModItems {

    public static final Item CATENARY_TOOL = Registry.register(
            Registries.ITEM,
            new Identifier(MtrCatenaryTool.MOD_ID, "catenary_tool"),
            new CatenaryToolItem(new Item.Settings().maxCount(1))
    );

    private ModItems() {
    }

    public static void register() {
        // 触发类加载完成静态注册
    }
}
