package org.mtr.catenarytool;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.itemgroup.v1.ItemGroupEvents;
import net.minecraft.item.ItemGroup;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.util.Identifier;
import org.mtr.catenarytool.compat.ModCompatibility;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.registry.ModItems;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class MtrCatenaryTool implements ModInitializer {

    public static final String MOD_ID = "mtr_catenary_tool";
    public static final String MOD_NAME = "MTR Catenary Tool";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_NAME);
    private static volatile ModCompatibility.Report dependencyReport = ModCompatibility.check();

    public static ModCompatibility.Report dependencyReport() {
        return dependencyReport;
    }

    public static void refreshDependencyReport() {
        dependencyReport = ModCompatibility.check();
    }

    @Override
    public void onInitialize() {
        CatenaryConfig.load();

        ModCompatibility.Report report = ModCompatibility.check();
        dependencyReport = report;
        if (!report.ok()) {
            // 不再直接抛出异常中止加载：记录缺失项，由客户端展示安全退出界面，功能入口保持禁用。
            LOGGER.error("MTR-catenary-tool dependency check failed, catenary tool features disabled: {}", report.summary());
            return;
        }

        ModItems.register();
        org.mtr.catenarytool.generation.GenerationService.registerServer();

        ItemGroupEvents.modifyEntriesEvent(
                RegistryKey.of(RegistryKeys.ITEM_GROUP, new Identifier("mtr", "station_building_blocks"))
        ).register(entries -> entries.add(ModItems.CATENARY_TOOL));

        LOGGER.info("MTR-catenary-tool loaded ({})", report.summary());
    }
}
