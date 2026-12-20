package org.mtr.catenarytool.assets;

import net.minecraft.block.Block;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import org.mtr.catenarytool.config.CatenaryConfig;

/**
 * 从已注册方块（MSD 标准件与资源包/模组方块）扫描候选部件进入待分类池。
 * 仅记录方块 ID 与引用，不复制模型本体。
 */
public final class AssetScanner {

    private AssetScanner() {
    }

    public static int scanRegistry(AssetLibrary library) {
        if (library == null) {
            return 0;
        }
        int added = 0;
        for (Block block : Registries.BLOCK) {
            Identifier id = Registries.BLOCK.getId(block);
            String namespace = id.getNamespace();
            String path = id.getPath();
            boolean msd = "msd".equals(namespace);
            boolean candidate = msd || path.contains("catenary") || path.contains("overhead")
                    || path.contains("contact_line");
            if (!candidate) {
                continue;
            }
            String blockId = id.toString();
            AssetLibrary.AssetSource source = msd
                    ? AssetLibrary.AssetSource.MSD_STANDARD
                    : AssetLibrary.AssetSource.RESOURCE_PACK;
            String name = block.getName().getString();
            if (library.addAsset(blockId, name, source, AssetLibrary.inferType(blockId), true)) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    for (long tagId : library.suggestTags(asset)) {
                        if (!asset.tags.contains(tagId)) {
                            asset.tags.add(tagId);
                        }
                    }
                }
                added++;
            }
        }
        if (added > 0) {
            library.save();
        }
        return added;
    }

    public static AssetLibrary.AssetItem addLocalImport(AssetLibrary library, String blockId, String name, String type) {
        if (library == null || blockId == null || blockId.trim().isEmpty()) {
            return null;
        }
        Identifier id = Identifier.tryParse(blockId.trim());
        if (id == null) {
            return null;
        }
        String normalized = id.toString();
        if (library.findAsset(normalized) != null) {
            return null;
        }
        String displayName = name == null || name.trim().isEmpty() ? normalized : name.trim();
        String resolvedType = type == null || type.isEmpty() ? AssetLibrary.inferType(normalized) : type;
        if (library.addAsset(normalized, displayName, AssetLibrary.AssetSource.LOCAL_IMPORT, resolvedType, true)) {
            AssetLibrary.AssetItem asset = library.findAsset(normalized);
            library.save();
            return asset;
        }
        return null;
    }
}
