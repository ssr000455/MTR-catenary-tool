package org.mtr.catenarytool.assets;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.text.Text;
import org.mtr.catenarytool.MtrCatenaryTool;
import org.mtr.catenarytool.config.CatenaryConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 样式资产库：模型/方块资产、标签、多级分组、自定义样式与版本历史的持久化数据。
 * 仅保存配置与方块 ID 引用，不包含任何模型本体。
 */
public final class AssetLibrary {

    public static final int FILE_VERSION = 1;
    private static final String FILE_NAME = "mtr-catenary-tool-assets.json";
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static AssetLibrary instance;
    private static boolean loaded = false;

    public enum AssetSource {
        MSD_STANDARD("msd_standard"),
        LOCAL_IMPORT("local_import"),
        RESOURCE_PACK("resource_pack");

        private final String key;

        AssetSource(String key) {
            this.key = key;
        }

        public String key() {
            return key;
        }

        public String translationKey() {
            return "assets.mtr_catenary_tool.source." + key;
        }

        public static AssetSource fromKey(String key) {
            if (key != null) {
                for (AssetSource source : values()) {
                    if (source.key.equals(key)) {
                        return source;
                    }
                }
            }
            return MSD_STANDARD;
        }
    }

    public static final class AssetItem {
        public String blockId = "";
        public String name = "";
        public String source = AssetSource.MSD_STANDARD.key();
        public String type = "other";
        public boolean favorite;
        public long lastUsed;
        public boolean pendingClassification = true;
        public boolean enabled = true;
        public long groupId = -1L;
        public List<Long> tags = new ArrayList<>();

        public AssetSource sourceEnum() {
            return AssetSource.fromKey(source);
        }
    }

    public static final class AssetTag {
        public long id;
        public String name = "";
        public String color = "#38BDF8";
        public String builtinKey = "";

        public String displayName() {
            if (builtinKey != null && !builtinKey.isEmpty()) {
                return Text.translatable(builtinKey).getString();
            }
            return name == null || name.isEmpty()
                    ? Text.translatable("assets.mtr_catenary_tool.unnamed_tag").getString() : name;
        }
    }

    public static final class StyleGroup {
        public long id;
        public String name = "";
        public String builtinKey = "";
        public long parentId = -1L;
        public int order = 0;
        public boolean enabled = true;
        public boolean defaultGroup = false;

        public String displayName() {
            if (builtinKey != null && !builtinKey.isEmpty()) {
                return Text.translatable(builtinKey).getString();
            }
            return name == null || name.isEmpty()
                    ? Text.translatable("assets.mtr_catenary_tool.unnamed_group").getString() : name;
        }
    }

    public static final class StyleVersion {
        public int version;
        public long time;
        public String note = "";
    }

    public static final class StyleDefinition {
        public long id;
        public String name = "";
        public String template = "single_track_single_arm";
        public String parentStyle = "";
        public boolean calibrated;
        public boolean enabled = true;
        public long groupId = -1L;
        public List<Long> tags = new ArrayList<>();
        public int version = 1;
        public List<CatenaryConfig.MsdPart> parts = new ArrayList<>();
        public List<String> overriddenParts = new ArrayList<>();
        public List<StyleVersion> history = new ArrayList<>();

        public String key() {
            return styleKey(id);
        }
    }

    public long nextId = 1L;
    public List<AssetItem> assets = new ArrayList<>();
    public List<AssetTag> tags = new ArrayList<>();
    public List<StyleGroup> groups = new ArrayList<>();
    public List<StyleDefinition> styles = new ArrayList<>();

    private AssetLibrary() {
    }

    public static String styleKey(long id) {
        return "style_" + id;
    }

    public static long styleIdFromKey(String key) {
        if (key == null || !key.startsWith("style_")) {
            return -1L;
        }
        try {
            return Long.parseLong(key.substring("style_".length()));
        } catch (NumberFormatException e) {
            return -1L;
        }
    }

    public static AssetLibrary get() {
        if (!loaded) {
            loaded = true;
            instance = load();
        }
        return instance;
    }

    private static AssetLibrary load() {
        Path path = libraryPath();
        AssetLibrary library = null;
        if (Files.isRegularFile(path)) {
            try {
                String json = Files.readString(path, StandardCharsets.UTF_8);
                library = GSON.fromJson(json, AssetLibrary.class);
            } catch (Exception e) {
                MtrCatenaryTool.LOGGER.warn("Failed to read asset library: {}", e.getMessage());
            }
        }
        if (library == null) {
            library = new AssetLibrary();
        }
        library.normalize();
        library.save();
        return library;
    }

    public void normalize() {
        if (assets == null) {
            assets = new ArrayList<>();
        }
        if (tags == null) {
            tags = new ArrayList<>();
        }
        if (groups == null) {
            groups = new ArrayList<>();
        }
        if (styles == null) {
            styles = new ArrayList<>();
        }
        long maxId = Math.max(1L, nextId);
        for (AssetTag tag : tags) {
            if (tag != null) {
                maxId = Math.max(maxId, tag.id + 1L);
            }
        }
        for (StyleGroup group : groups) {
            if (group != null) {
                maxId = Math.max(maxId, group.id + 1L);
            }
        }
        for (StyleDefinition style : styles) {
            if (style != null) {
                maxId = Math.max(maxId, style.id + 1L);
            }
        }
        nextId = maxId;
        if (tags.isEmpty()) {
            seedTags();
        }
        if (groups.isEmpty()) {
            StyleGroup group = new StyleGroup();
            group.id = nextId++;
            group.builtinKey = "group.mtr_catenary_tool.default_group";
            group.order = 0;
            group.defaultGroup = true;
            groups.add(group);
        }
        for (StyleDefinition style : styles) {
            if (style == null) {
                continue;
            }
            if (style.name == null) {
                style.name = "";
            }
            if (style.template == null || !CatenaryConfig.TEMPLATE_IDS.contains(style.template)) {
                style.template = CatenaryConfig.TEMPLATE_IDS.get(0);
            }
            if (style.parentStyle == null) {
                style.parentStyle = "";
            }
            if (style.parts == null) {
                style.parts = new ArrayList<>();
            }
            if (style.overriddenParts == null) {
                style.overriddenParts = new ArrayList<>();
            }
            if (style.tags == null) {
                style.tags = new ArrayList<>();
            }
            if (style.history == null) {
                style.history = new ArrayList<>();
            }
            for (CatenaryConfig.MsdPart part : style.parts) {
                if (part != null) {
                    part.normalizeCandidates();
                    part.fillDefaults();
                }
            }
        }
        for (AssetItem asset : assets) {
            if (asset == null) {
                continue;
            }
            if (asset.tags == null) {
                asset.tags = new ArrayList<>();
            }
            if (asset.source == null) {
                asset.source = AssetSource.MSD_STANDARD.key();
            }
            if (asset.type == null || asset.type.isEmpty()) {
                asset.type = inferType(asset.blockId);
            }
            if (asset.name == null) {
                asset.name = "";
            }
        }
        assets.removeIf(Objects::isNull);
        tags.removeIf(Objects::isNull);
        groups.removeIf(Objects::isNull);
        styles.removeIf(Objects::isNull);
        for (StyleGroup group : groups) {
            if (group.name == null) {
                group.name = "";
            }
            if (group.builtinKey == null) {
                group.builtinKey = "";
            }
        }
    }

    private void seedTags() {
        String[][] seeds = {
                {"tags.mtr_catenary_tool.single", "#38BDF8"},
                {"tags.mtr_catenary_tool.double", "#F59E0B"},
                {"tags.mtr_catenary_tool.gantry", "#A78BFA"},
                {"tags.mtr_catenary_tool.tunnel", "#94A3B8"},
                {"tags.mtr_catenary_tool.elevated", "#22C55E"},
                {"tags.mtr_catenary_tool.station", "#EF4444"},
                {"tags.mtr_catenary_tool.test", "#E5E7EB"},
                {"tags.mtr_catenary_tool.disabled", "#6B7280"}
        };
        for (String[] seed : seeds) {
            AssetTag tag = new AssetTag();
            tag.id = nextId++;
            tag.builtinKey = seed[0];
            tag.name = seed[0];
            tag.color = seed[1];
            tags.add(tag);
        }
    }

    public static Path libraryPath() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    public static Path exportPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("mtr-catenary-tool-assets-export.json");
    }

    public void save() {
        Path path = libraryPath();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(this), StandardCharsets.UTF_8);
        } catch (IOException e) {
            MtrCatenaryTool.LOGGER.warn("Failed to save asset library: {}", e.getMessage());
        }
    }

    // ---------------------------------------------------------------------
    // 资产
    // ---------------------------------------------------------------------

    public static String inferType(String blockId) {
        String path = blockId == null ? "" : blockId.toLowerCase();
        if (path.contains("pole") || path.contains("rack_pole")) {
            return "pole";
        }
        if (path.contains("catenary_with_long") || path.contains("single_arm")) {
            return "single_arm";
        }
        if (path.contains("catenary_with_short") || path.contains("double_arm")) {
            return "double_arm";
        }
        if (path.contains("pole_top") || path.contains("catenary_rack_") || path.contains("gantry")) {
            return "gantry";
        }
        if (path.contains("node") || path.contains("connector")) {
            return "node";
        }
        return "other";
    }

    public static List<String> PART_TYPES = List.of("pole", "single_arm", "double_arm", "gantry", "node", "other");

    public AssetItem findAsset(String blockId) {
        if (blockId == null) {
            return null;
        }
        for (AssetItem asset : assets) {
            if (blockId.equals(asset.blockId)) {
                return asset;
            }
        }
        return null;
    }

    public boolean addAsset(String blockId, String name, AssetSource source, String type, boolean pending) {
        if (blockId == null || blockId.trim().isEmpty() || findAsset(blockId) != null) {
            return false;
        }
        AssetItem asset = new AssetItem();
        asset.blockId = blockId.trim();
        asset.name = name == null || name.isEmpty() ? asset.blockId : name;
        asset.source = (source == null ? AssetSource.MSD_STANDARD : source).key();
        asset.type = type == null || type.isEmpty() ? inferType(asset.blockId) : type;
        asset.pendingClassification = pending;
        assets.add(asset);
        return true;
    }

    public boolean removeAsset(String blockId) {
        return assets.removeIf(asset -> asset.blockId.equals(blockId));
    }

    public void toggleFavorite(AssetItem asset) {
        if (asset != null) {
            asset.favorite = !asset.favorite;
        }
    }

    public void markUsed(AssetItem asset) {
        if (asset != null) {
            asset.lastUsed = System.currentTimeMillis();
        }
    }

    public void setAssetGroup(AssetItem asset, long groupId) {
        if (asset != null) {
            asset.groupId = groupId;
        }
    }

    public void toggleAssetTag(AssetItem asset, long tagId) {
        if (asset == null) {
            return;
        }
        if (!asset.tags.remove(tagId)) {
            asset.tags.add(tagId);
        }
    }

    public void addTagToAsset(AssetItem asset, long tagId) {
        if (asset != null && !asset.tags.contains(tagId)) {
            asset.tags.add(tagId);
        }
    }

    public void removeTagFromAsset(AssetItem asset, long tagId) {
        if (asset != null) {
            asset.tags.remove(tagId);
        }
    }

    public List<AssetItem> filteredAssets(String query, String sourceKey, String type, boolean pendingOnly,
                                          boolean favoriteOnly, long groupId, long tagId) {
        List<AssetItem> result = new ArrayList<>();
        String q = query == null ? "" : query.trim().toLowerCase();
        for (AssetItem asset : assets) {
            if (!q.isEmpty() && !asset.name.toLowerCase().contains(q)
                    && !asset.blockId.toLowerCase().contains(q)) {
                continue;
            }
            if (sourceKey != null && !sourceKey.isEmpty() && !sourceKey.equals(asset.source)) {
                continue;
            }
            if (type != null && !type.isEmpty() && !type.equals(asset.type)) {
                continue;
            }
            if (pendingOnly && !asset.pendingClassification) {
                continue;
            }
            if (favoriteOnly && !asset.favorite) {
                continue;
            }
            if (groupId > 0L && asset.groupId != groupId) {
                continue;
            }
            if (tagId > 0L && !asset.tags.contains(tagId)) {
                continue;
            }
            result.add(asset);
        }
        return result;
    }

    public List<Long> suggestTags(AssetItem asset) {
        List<Long> result = new ArrayList<>();
        if (asset == null) {
            return result;
        }
        String path = asset.blockId == null ? "" : asset.blockId.toLowerCase();
        String type = asset.type == null ? "" : asset.type;
        if ("single_arm".equals(type)) {
            addBuiltinTag(result, "tags.mtr_catenary_tool.single");
        } else if ("double_arm".equals(type)) {
            addBuiltinTag(result, "tags.mtr_catenary_tool.double");
        } else if ("gantry".equals(type)) {
            addBuiltinTag(result, "tags.mtr_catenary_tool.gantry");
        }
        if (path.contains("tunnel") || path.contains("ceiling") || path.contains("roof")) {
            addBuiltinTag(result, "tags.mtr_catenary_tool.tunnel");
        }
        if (path.contains("bridge") || path.contains("rack") || path.contains("pole_top")) {
            addBuiltinTag(result, "tags.mtr_catenary_tool.elevated");
        }
        if (path.contains("station") || path.contains("platform")) {
            addBuiltinTag(result, "tags.mtr_catenary_tool.station");
        }
        if (!CatenaryConfig.isMsdBlockId(asset.blockId)) {
            addBuiltinTag(result, "tags.mtr_catenary_tool.test");
        }
        return result;
    }

    private void addBuiltinTag(List<Long> result, String builtinKey) {
        for (AssetTag tag : tags) {
            if (builtinKey.equals(tag.builtinKey) && !result.contains(tag.id)) {
                result.add(tag.id);
                return;
            }
        }
    }

    // ---------------------------------------------------------------------
    // 标签
    // ---------------------------------------------------------------------

    public AssetTag findTag(long tagId) {
        for (AssetTag tag : tags) {
            if (tag.id == tagId) {
                return tag;
            }
        }
        return null;
    }

    public AssetTag addTag(String name, String color) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        AssetTag tag = new AssetTag();
        tag.id = nextId++;
        tag.name = name.trim();
        tag.color = color == null || color.isEmpty() ? "#38BDF8" : color;
        tags.add(tag);
        return tag;
    }

    public boolean renameTag(long tagId, String name) {
        AssetTag tag = findTag(tagId);
        if (tag == null || name == null || name.trim().isEmpty()) {
            return false;
        }
        tag.name = name.trim();
        tag.builtinKey = "";
        return true;
    }

    public boolean setTagColor(long tagId, String color) {
        AssetTag tag = findTag(tagId);
        if (tag == null || color == null || color.trim().isEmpty()) {
            return false;
        }
        tag.color = color.trim();
        return true;
    }

    public boolean mergeTag(long fromId, long toId) {
        if (fromId == toId) {
            return false;
        }
        AssetTag from = findTag(fromId);
        AssetTag to = findTag(toId);
        if (from == null || to == null) {
            return false;
        }
        for (AssetItem asset : assets) {
            if (asset.tags.remove(fromId) && !asset.tags.contains(toId)) {
                asset.tags.add(toId);
            }
        }
        for (StyleDefinition style : styles) {
            if (style.tags.remove(fromId) && !style.tags.contains(toId)) {
                style.tags.add(toId);
            }
        }
        tags.remove(from);
        return true;
    }

    public boolean deleteTag(long tagId) {
        AssetTag tag = findTag(tagId);
        if (tag == null) {
            return false;
        }
        for (AssetItem asset : assets) {
            asset.tags.remove(tagId);
        }
        for (StyleDefinition style : styles) {
            style.tags.remove(tagId);
        }
        tags.remove(tag);
        return true;
    }

    public String tagNames(List<Long> tagIds) {
        List<String> names = new ArrayList<>();
        if (tagIds != null) {
            for (long id : tagIds) {
                AssetTag tag = findTag(id);
                if (tag != null) {
                    names.add(tag.displayName());
                }
            }
        }
        return names.isEmpty() ? "-" : String.join(", ", names);
    }

    // ---------------------------------------------------------------------
    // 分组
    // ---------------------------------------------------------------------

    public StyleGroup findGroup(long groupId) {
        for (StyleGroup group : groups) {
            if (group.id == groupId) {
                return group;
            }
        }
        return null;
    }

    public StyleGroup defaultGroup() {
        for (StyleGroup group : groups) {
            if (group.defaultGroup) {
                return group;
            }
        }
        return groups.isEmpty() ? null : groups.get(0);
    }

    public StyleGroup addGroup(String name, long parentId) {
        if (name == null || name.trim().isEmpty()) {
            return null;
        }
        if (parentId > 0L && findGroup(parentId) == null) {
            parentId = -1L;
        }
        StyleGroup group = new StyleGroup();
        group.id = nextId++;
        group.name = name.trim();
        group.parentId = parentId;
        group.order = siblings(parentId).size();
        groups.add(group);
        return group;
    }

    public boolean renameGroup(long groupId, String name) {
        StyleGroup group = findGroup(groupId);
        if (group == null || name == null || name.trim().isEmpty()) {
            return false;
        }
        group.name = name.trim();
        group.builtinKey = "";
        return true;
    }

    public boolean setGroupEnabled(long groupId, boolean enabled) {
        StyleGroup group = findGroup(groupId);
        if (group == null) {
            return false;
        }
        group.enabled = enabled;
        return true;
    }

    public boolean isGroupEnabled(long groupId) {
        StyleGroup group = findGroup(groupId);
        if (group == null) {
            return true;
        }
        int guard = 0;
        while (group != null && guard++ < 64) {
            if (!group.enabled) {
                return false;
            }
            group = group.parentId > 0L ? findGroup(group.parentId) : null;
        }
        return true;
    }

    public boolean setDefaultGroup(long groupId) {
        StyleGroup group = findGroup(groupId);
        if (group == null) {
            return false;
        }
        for (StyleGroup candidate : groups) {
            candidate.defaultGroup = candidate.id == groupId;
        }
        return true;
    }

    public boolean moveGroup(long groupId, int delta) {
        StyleGroup group = findGroup(groupId);
        if (group == null || delta == 0) {
            return false;
        }
        List<StyleGroup> siblings = siblings(group.parentId);
        int index = siblings.indexOf(group);
        int target = index + delta;
        if (index < 0 || target < 0 || target >= siblings.size()) {
            return false;
        }
        Collections.swap(siblings, index, target);
        for (int i = 0; i < siblings.size(); i++) {
            siblings.get(i).order = i;
        }
        return true;
    }

    public boolean setGroupParent(long groupId, long parentId, boolean cycleToNext) {
        StyleGroup group = findGroup(groupId);
        if (group == null) {
            return false;
        }
        if (parentId == groupId) {
            return false;
        }
        if (parentId > 0L) {
            StyleGroup candidate = findGroup(parentId);
            if (candidate == null) {
                return false;
            }
            // 禁止形成环
            int guard = 0;
            while (candidate != null && guard++ < 64) {
                if (candidate.id == groupId) {
                    return false;
                }
                candidate = candidate.parentId > 0L ? findGroup(candidate.parentId) : null;
            }
        }
        group.parentId = parentId;
        group.order = siblings(parentId).size();
        return true;
    }

    public long cycleGroupParent(long groupId, boolean forward) {
        StyleGroup group = findGroup(groupId);
        if (group == null) {
            return -2L;
        }
        List<Long> candidates = new ArrayList<>();
        candidates.add(-1L);
        for (StyleGroup candidate : groups) {
            if (candidate.id != groupId) {
                candidates.add(candidate.id);
            }
        }
        int index = candidates.indexOf(group.parentId);
        int step = forward ? 1 : -1;
        for (int attempt = 0; attempt < candidates.size(); attempt++) {
            index = ((index + step) % candidates.size() + candidates.size()) % candidates.size();
            long next = candidates.get(index);
            if (next == group.parentId || canSetParent(group, next)) {
                group.parentId = next;
                group.order = siblings(next).size();
                return next;
            }
        }
        return group.parentId;
    }

    private boolean canSetParent(StyleGroup group, long parentId) {
        long saved = group.parentId;
        boolean ok = setGroupParent(group.id, parentId, false);
        group.parentId = saved;
        return ok;
    }

    public boolean deleteGroup(long groupId) {
        StyleGroup group = findGroup(groupId);
        if (group == null || group.defaultGroup) {
            return false;
        }
        long parent = group.parentId;
        for (StyleGroup child : groups) {
            if (child.parentId == groupId) {
                child.parentId = parent;
            }
        }
        for (AssetItem asset : assets) {
            if (asset.groupId == groupId) {
                asset.groupId = -1L;
            }
        }
        for (StyleDefinition style : styles) {
            if (style.groupId == groupId) {
                style.groupId = -1L;
            }
        }
        groups.remove(group);
        return true;
    }

    public List<StyleGroup> siblings(long parentId) {
        List<StyleGroup> result = new ArrayList<>();
        for (StyleGroup group : groups) {
            if (group.parentId == parentId) {
                result.add(group);
            }
        }
        result.sort(Comparator.comparingInt((StyleGroup g) -> g.order).thenComparingLong(g -> g.id));
        return result;
    }

    public List<StyleGroup> orderedGroups() {
        List<StyleGroup> result = new ArrayList<>();
        appendGroups(-1L, 0, result);
        return result;
    }

    private void appendGroups(long parentId, int depth, List<StyleGroup> result) {
        if (depth > 32) {
            return;
        }
        for (StyleGroup group : siblings(parentId)) {
            result.add(group);
            appendGroups(group.id, depth + 1, result);
        }
    }

    public int groupDepth(long groupId) {
        int depth = 0;
        StyleGroup group = findGroup(groupId);
        int guard = 0;
        while (group != null && group.parentId > 0L && guard++ < 64) {
            depth++;
            group = findGroup(group.parentId);
        }
        return depth;
    }

    public String groupDisplayName(long groupId) {
        StyleGroup group = findGroup(groupId);
        return group == null
                ? Text.translatable("assets.mtr_catenary_tool.no_group").getString()
                : group.displayName();
    }

    // ---------------------------------------------------------------------
    // 样式
    // ---------------------------------------------------------------------

    public StyleDefinition findStyleByKey(String key) {
        long id = styleIdFromKey(key);
        if (id < 0L) {
            return null;
        }
        for (StyleDefinition style : styles) {
            if (style.id == id) {
                return style;
            }
        }
        return null;
    }

    public StyleDefinition findStyle(long styleId) {
        for (StyleDefinition style : styles) {
            if (style.id == styleId) {
                return style;
            }
        }
        return null;
    }

    public static List<CatenaryConfig.MsdPart> defaultParts() {
        List<CatenaryConfig.MsdPart> result = new ArrayList<>();
        for (CatenaryConfig.MsdPart part : CatenaryConfig.MsdMapping.defaultParts()) {
            result.add(part.copy());
        }
        return result;
    }

    public static List<CatenaryConfig.MsdPart> copyParts(List<CatenaryConfig.MsdPart> source) {
        List<CatenaryConfig.MsdPart> result = new ArrayList<>();
        if (source != null) {
            for (CatenaryConfig.MsdPart part : source) {
                if (part != null) {
                    result.add(part.copy());
                }
            }
        }
        return result;
    }

    public List<CatenaryConfig.MsdPart> resolveParts(StyleDefinition style) {
        if (style == null) {
            return defaultParts();
        }
        if (style.parentStyle != null && !style.parentStyle.isEmpty()) {
            StyleDefinition parent = findStyleByKey(style.parentStyle);
            if (parent != null && parent != style) {
                List<CatenaryConfig.MsdPart> base = resolveParts(parent);
                if (style.overriddenParts == null || style.overriddenParts.isEmpty()) {
                    return base;
                }
                Map<String, CatenaryConfig.MsdPart> overrides = new LinkedHashMap<>();
                for (CatenaryConfig.MsdPart part : style.parts) {
                    if (part != null && style.overriddenParts.contains(part.id)) {
                        overrides.put(part.id, part.copy());
                    }
                }
                List<CatenaryConfig.MsdPart> result = new ArrayList<>();
                Set<String> applied = new LinkedHashSet<>();
                for (CatenaryConfig.MsdPart part : base) {
                    if (overrides.containsKey(part.id)) {
                        result.add(overrides.get(part.id));
                        applied.add(part.id);
                    } else {
                        result.add(part.copy());
                    }
                }
                for (Map.Entry<String, CatenaryConfig.MsdPart> entry : overrides.entrySet()) {
                    if (!applied.contains(entry.getKey())) {
                        result.add(entry.getValue());
                    }
                }
                return result;
            }
        }
        if (style.parts == null || style.parts.isEmpty()) {
            return defaultParts();
        }
        return copyParts(style.parts);
    }

    public static CatenaryConfig.MsdPart findPart(List<CatenaryConfig.MsdPart> parts, String partId) {
        if (parts == null) {
            return null;
        }
        for (CatenaryConfig.MsdPart part : parts) {
            if (part != null && partId.equals(part.id)) {
                return part;
            }
        }
        return null;
    }

    public StyleDefinition createStyleFromCurrent(String name, String template) {
        StyleDefinition style = new StyleDefinition();
        style.id = nextId++;
        style.name = name == null || name.trim().isEmpty()
                ? Text.translatable("assets.mtr_catenary_tool.new_style_name").getString() : name.trim();
        style.template = template == null || !CatenaryConfig.TEMPLATE_IDS.contains(template)
                ? CatenaryConfig.TEMPLATE_IDS.get(0) : template;
        CatenaryConfig config = CatenaryConfig.get();
        if (config != null && config.msdMapping != null && config.msdMapping.parts != null) {
            style.parts = copyParts(config.msdMapping.parts);
        } else {
            style.parts = defaultParts();
        }
        style.calibrated = false;
        style.overriddenParts = new ArrayList<>();
        for (CatenaryConfig.MsdPart part : style.parts) {
            style.overriddenParts.add(part.id);
        }
        addVersion(style, "created from current mapping");
        styles.add(style);
        return style;
    }

    public StyleDefinition createStyleFromAssets(String name, String template, List<AssetItem> selectedAssets) {
        StyleDefinition style = new StyleDefinition();
        style.id = nextId++;
        style.name = name == null || name.trim().isEmpty()
                ? Text.translatable("assets.mtr_catenary_tool.new_style_name").getString() : name.trim();
        style.template = template == null || !CatenaryConfig.TEMPLATE_IDS.contains(template)
                ? CatenaryConfig.TEMPLATE_IDS.get(0) : template;
        style.parts = defaultParts();
        if (selectedAssets != null) {
            for (AssetItem asset : selectedAssets) {
                if (asset == null || asset.type == null || "other".equals(asset.type)) {
                    continue;
                }
                if (!CatenaryConfig.isMsdBlockId(asset.blockId)) {
                    continue;
                }
                for (CatenaryConfig.MsdPart part : style.parts) {
                    if (part.id.equals(asset.type)) {
                        part.blockIds = new ArrayList<>(List.of(asset.blockId));
                        markUsed(asset);
                        break;
                    }
                }
            }
        }
        style.calibrated = false;
        style.overriddenParts = new ArrayList<>();
        addVersion(style, "created from assets");
        styles.add(style);
        return style;
    }

    public StyleDefinition deriveStyle(long parentId, String name) {
        StyleDefinition parent = findStyle(parentId);
        if (parent == null) {
            return null;
        }
        StyleDefinition style = new StyleDefinition();
        style.id = nextId++;
        style.name = name == null || name.trim().isEmpty()
                ? parent.name + " +" : name.trim();
        style.template = parent.template;
        style.parentStyle = parent.key();
        style.parts = resolveParts(parent);
        style.calibrated = parent.calibrated;
        style.groupId = parent.groupId;
        style.tags = new ArrayList<>(parent.tags);
        style.overriddenParts = new ArrayList<>();
        addVersion(style, "derived from " + parent.name);
        styles.add(style);
        return style;
    }

    public StyleDefinition duplicateStyle(long styleId, String name) {
        StyleDefinition source = findStyle(styleId);
        if (source == null) {
            return null;
        }
        StyleDefinition style = new StyleDefinition();
        style.id = nextId++;
        style.name = name == null || name.trim().isEmpty()
                ? source.name + " copy" : name.trim();
        style.template = source.template;
        style.parentStyle = source.parentStyle;
        style.calibrated = source.calibrated;
        style.enabled = source.enabled;
        style.groupId = source.groupId;
        style.tags = new ArrayList<>(source.tags);
        style.parts = resolveParts(source);
        style.overriddenParts = new ArrayList<>(source.overriddenParts);
        style.version = source.version;
        if (source.history != null) {
            for (StyleVersion version : source.history) {
                StyleVersion copy = new StyleVersion();
                copy.version = version.version;
                copy.time = version.time;
                copy.note = version.note;
                style.history.add(copy);
            }
        }
        addVersion(style, "duplicated");
        styles.add(style);
        return style;
    }

    public boolean deleteStyle(long styleId) {
        StyleDefinition style = findStyle(styleId);
        if (style == null) {
            return false;
        }
        for (StyleDefinition child : styles) {
            if (style.key().equals(child.parentStyle)) {
                child.parentStyle = "";
                child.overriddenParts = new ArrayList<>();
                child.parts = resolveParts(child);
            }
        }
        styles.remove(style);
        return true;
    }

    public boolean renameStyle(long styleId, String name) {
        StyleDefinition style = findStyle(styleId);
        if (style == null || name == null || name.trim().isEmpty()) {
            return false;
        }
        style.name = name.trim();
        addVersion(style, "renamed");
        return true;
    }

    public boolean setStyleEnabled(long styleId, boolean enabled) {
        StyleDefinition style = findStyle(styleId);
        if (style == null) {
            return false;
        }
        style.enabled = enabled;
        return true;
    }

    public boolean setStyleGroup(long styleId, long groupId) {
        StyleDefinition style = findStyle(styleId);
        if (style == null) {
            return false;
        }
        style.groupId = groupId;
        return true;
    }

    public boolean setStyleTemplate(long styleId, String template) {
        StyleDefinition style = findStyle(styleId);
        if (style == null || template == null || !CatenaryConfig.TEMPLATE_IDS.contains(template)) {
            return false;
        }
        style.template = template;
        addVersion(style, "template -> " + template);
        return true;
    }

    public boolean setStyleCalibrated(long styleId, boolean calibrated) {
        StyleDefinition style = findStyle(styleId);
        if (style == null) {
            return false;
        }
        style.calibrated = calibrated;
        addVersion(style, calibrated ? "marked calibrated" : "marked uncalibrated");
        return true;
    }

    public boolean updateStyleParts(long styleId, List<CatenaryConfig.MsdPart> newParts, boolean calibrated,
                                    String note) {
        StyleDefinition style = findStyle(styleId);
        if (style == null || newParts == null) {
            return false;
        }
        style.parts = copyParts(newParts);
        for (CatenaryConfig.MsdPart part : style.parts) {
            part.normalizeCandidates();
            part.fillDefaults();
        }
        List<CatenaryConfig.MsdPart> base;
        if (style.parentStyle != null && !style.parentStyle.isEmpty()
                && findStyleByKey(style.parentStyle) != null) {
            base = resolveParts(findStyleByKey(style.parentStyle));
        } else {
            base = defaultParts();
        }
        List<String> overrides = new ArrayList<>();
        for (CatenaryConfig.MsdPart part : style.parts) {
            CatenaryConfig.MsdPart basePart = findPart(base, part.id);
            if (!samePart(part, basePart)) {
                overrides.add(part.id);
            }
        }
        style.overriddenParts = overrides;
        style.calibrated = calibrated;
        addVersion(style, note == null || note.isEmpty() ? "calibrated" : note);
        return true;
    }

    public boolean resetStyleToDefault(long styleId) {
        StyleDefinition style = findStyle(styleId);
        if (style == null) {
            return false;
        }
        style.parentStyle = "";
        style.parts = defaultParts();
        style.overriddenParts = new ArrayList<>();
        for (CatenaryConfig.MsdPart part : style.parts) {
            style.overriddenParts.add(part.id);
        }
        style.calibrated = false;
        addVersion(style, "reset to default");
        return true;
    }

    private static boolean samePart(CatenaryConfig.MsdPart a, CatenaryConfig.MsdPart b) {
        if (a == null || b == null) {
            return a == b;
        }
        return Objects.equals(a.blockIds, b.blockIds)
                && Double.compare(a.yawOffset, b.yawOffset) == 0
                && Double.compare(a.pitchOffset, b.pitchOffset) == 0
                && Double.compare(a.rollOffset, b.rollOffset) == 0
                && Double.compare(a.anchorX, b.anchorX) == 0
                && Double.compare(a.anchorY, b.anchorY) == 0
                && Double.compare(a.anchorZ, b.anchorZ) == 0
                && Double.compare(a.minHeight, b.minHeight) == 0
                && Double.compare(a.maxHeight, b.maxHeight) == 0
                && Double.compare(a.minSideOffset, b.minSideOffset) == 0
                && Double.compare(a.maxSideOffset, b.maxSideOffset) == 0;
    }

    private void addVersion(StyleDefinition style, String note) {
        if (style.history == null) {
            style.history = new ArrayList<>();
        }
        style.version = Math.max(style.version, 0) + 1;
        StyleVersion version = new StyleVersion();
        version.version = style.version;
        version.time = System.currentTimeMillis();
        version.note = note == null ? "" : note;
        style.history.add(version);
        while (style.history.size() > 50) {
            style.history.remove(0);
        }
    }

    public List<String> enabledStyleIds() {
        List<String> result = new ArrayList<>(CatenaryConfig.TEMPLATE_IDS);
        List<StyleDefinition> ordered = new ArrayList<>(styles);
        ordered.sort(Comparator.comparingInt((StyleDefinition s) -> {
            StyleGroup group = findGroup(s.groupId);
            return group == null ? Integer.MAX_VALUE : group.order;
        }).thenComparingLong(s -> s.id));
        for (StyleDefinition style : ordered) {
            if (style.enabled && isGroupEnabled(style.groupId)) {
                result.add(style.key());
            }
        }
        return result;
    }

    public String styleDisplayName(String styleId) {
        if (styleId != null && styleId.startsWith("style_")) {
            StyleDefinition style = findStyleByKey(styleId);
            if (style != null && style.name != null && !style.name.isEmpty()) {
                return style.name;
            }
        }
        if (styleId != null && CatenaryConfig.TEMPLATE_IDS.contains(styleId)) {
            return Text.translatable("template.mtr_catenary_tool." + styleId).getString();
        }
        return Text.translatable("template.mtr_catenary_tool." + CatenaryConfig.TEMPLATE_IDS.get(0)).getString();
    }

    // ---------------------------------------------------------------------
    // 导入 / 导出（仅配置与引用，冲突重命名，解析失败不改动）
    // ---------------------------------------------------------------------

    public boolean exportLibrary() {
        Path path = exportPath();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(this), StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            MtrCatenaryTool.LOGGER.warn("Failed to export asset library: {}", e.getMessage());
            return false;
        }
    }

    public static final class ImportResult {
        public boolean success;
        public int assetsAdded;
        public int tagsAdded;
        public int groupsAdded;
        public int stylesAdded;
        public String error = "";
    }

    public ImportResult importLibrary() {
        ImportResult result = new ImportResult();
        Path path = exportPath();
        if (!Files.isRegularFile(path)) {
            result.error = Text.translatable("assets.mtr_catenary_tool.export_missing").getString();
            return result;
        }
        AssetLibrary imported;
        try {
            String json = Files.readString(path, StandardCharsets.UTF_8);
            imported = GSON.fromJson(json, AssetLibrary.class);
            if (imported == null) {
                throw new IllegalStateException("empty library");
            }
            imported.normalize();
        } catch (Exception e) {
            result.error = Text.translatable("assets.mtr_catenary_tool.import_failed", e.getMessage()).getString();
            return result;
        }
        // 在临时副本中合并，成功后一次性替换，异常时不改动当前数据
        AssetLibrary merged = new AssetLibrary();
        merged.nextId = Math.max(this.nextId, imported.nextId);
        merged.assets = deepCopyAssets(this);
        merged.tags = deepCopyTags(this);
        merged.groups = deepCopyGroups(this);
        merged.styles = deepCopyStyles(this);

        Map<Long, Long> tagMap = new LinkedHashMap<>();
        Map<Long, Long> groupMap = new LinkedHashMap<>();
        Map<Long, Long> styleMap = new LinkedHashMap<>();

        for (AssetTag tag : imported.tags) {
            AssetTag existing = null;
            for (AssetTag candidate : merged.tags) {
                if (!tag.builtinKey.isEmpty() && tag.builtinKey.equals(candidate.builtinKey)) {
                    existing = candidate;
                    break;
                }
                if (tag.builtinKey.isEmpty() && candidate.builtinKey.isEmpty()
                        && candidate.name.equals(tag.name)) {
                    existing = candidate;
                    break;
                }
            }
            if (existing != null) {
                tagMap.put(tag.id, existing.id);
            } else {
                AssetTag copy = new AssetTag();
                copy.id = merged.nextId++;
                copy.name = tag.name;
                copy.color = tag.color;
                copy.builtinKey = tag.builtinKey;
                merged.tags.add(copy);
                tagMap.put(tag.id, copy.id);
                result.tagsAdded++;
            }
        }
        for (StyleGroup group : imported.groups) {
            StyleGroup copy = new StyleGroup();
            copy.id = merged.nextId++;
            copy.name = group.name;
            copy.builtinKey = group.builtinKey;
            copy.enabled = group.enabled;
            copy.order = group.order;
            copy.defaultGroup = false;
            merged.groups.add(copy);
            groupMap.put(group.id, copy.id);
            result.groupsAdded++;
        }
        for (StyleGroup group : imported.groups) {
            long mappedId = groupMap.get(group.id);
            StyleGroup copy = merged.findGroup(mappedId);
            if (copy != null && group.parentId > 0L) {
                copy.parentId = groupMap.getOrDefault(group.parentId, -1L);
            }
        }
        for (StyleDefinition style : imported.styles) {
            StyleDefinition copy = new StyleDefinition();
            copy.id = merged.nextId++;
            copy.name = style.name;
            for (StyleDefinition existing : merged.styles) {
                if (existing.name.equalsIgnoreCase(copy.name)) {
                    copy.name = copy.name + " (" + copy.id + ")";
                    break;
                }
            }
            copy.template = style.template;
            copy.calibrated = style.calibrated;
            copy.enabled = style.enabled;
            copy.groupId = style.groupId > 0L ? groupMap.getOrDefault(style.groupId, -1L) : -1L;
            for (long tagId : style.tags) {
                Long mapped = tagMap.get(tagId);
                if (mapped != null) {
                    copy.tags.add(mapped);
                }
            }
            copy.parts = copyParts(style.parts);
            copy.overriddenParts = new ArrayList<>(style.overriddenParts);
            copy.version = style.version;
            copy.history = new ArrayList<>();
            if (style.history != null) {
                for (StyleVersion version : style.history) {
                    StyleVersion v = new StyleVersion();
                    v.version = version.version;
                    v.time = version.time;
                    v.note = version.note;
                    copy.history.add(v);
                }
            }
            merged.styles.add(copy);
            styleMap.put(style.id, copy.id);
            result.stylesAdded++;
        }
        for (StyleDefinition style : imported.styles) {
            if (style.parentStyle == null || style.parentStyle.isEmpty()) {
                continue;
            }
            long parentId = styleIdFromKey(style.parentStyle);
            StyleDefinition copy = merged.findStyle(styleMap.getOrDefault(style.id, -1L));
            if (copy != null && parentId >= 0L && styleMap.containsKey(parentId)) {
                copy.parentStyle = styleKey(styleMap.get(parentId));
            }
        }
        for (AssetItem asset : imported.assets) {
            if (merged.findAsset(asset.blockId) == null) {
                AssetItem copy = new AssetItem();
                copy.blockId = asset.blockId;
                copy.name = asset.name;
                copy.source = asset.source;
                copy.type = asset.type;
                copy.favorite = asset.favorite;
                copy.lastUsed = asset.lastUsed;
                copy.pendingClassification = asset.pendingClassification;
                copy.enabled = asset.enabled;
                copy.groupId = asset.groupId > 0L ? groupMap.getOrDefault(asset.groupId, -1L) : -1L;
                for (long tagId : asset.tags) {
                    Long mapped = tagMap.get(tagId);
                    if (mapped != null) {
                        copy.tags.add(mapped);
                    }
                }
                merged.assets.add(copy);
                result.assetsAdded++;
            }
        }
        merged.nextId = Math.max(merged.nextId, this.nextId);
        // 应用合并结果
        this.nextId = merged.nextId;
        this.assets = merged.assets;
        this.tags = merged.tags;
        this.groups = merged.groups;
        this.styles = merged.styles;
        save();
        result.success = true;
        return result;
    }

    private static List<AssetItem> deepCopyAssets(AssetLibrary library) {
        List<AssetItem> result = new ArrayList<>();
        for (AssetItem asset : library.assets) {
            AssetItem copy = new AssetItem();
            copy.blockId = asset.blockId;
            copy.name = asset.name;
            copy.source = asset.source;
            copy.type = asset.type;
            copy.favorite = asset.favorite;
            copy.lastUsed = asset.lastUsed;
            copy.pendingClassification = asset.pendingClassification;
            copy.enabled = asset.enabled;
            copy.groupId = asset.groupId;
            copy.tags = new ArrayList<>(asset.tags);
            result.add(copy);
        }
        return result;
    }

    private static List<AssetTag> deepCopyTags(AssetLibrary library) {
        List<AssetTag> result = new ArrayList<>();
        for (AssetTag tag : library.tags) {
            AssetTag copy = new AssetTag();
            copy.id = tag.id;
            copy.name = tag.name;
            copy.color = tag.color;
            copy.builtinKey = tag.builtinKey;
            result.add(copy);
        }
        return result;
    }

    private static List<StyleGroup> deepCopyGroups(AssetLibrary library) {
        List<StyleGroup> result = new ArrayList<>();
        for (StyleGroup group : library.groups) {
            StyleGroup copy = new StyleGroup();
            copy.id = group.id;
            copy.name = group.name;
            copy.builtinKey = group.builtinKey;
            copy.parentId = group.parentId;
            copy.order = group.order;
            copy.enabled = group.enabled;
            copy.defaultGroup = group.defaultGroup;
            result.add(copy);
        }
        return result;
    }

    private static List<StyleDefinition> deepCopyStyles(AssetLibrary library) {
        List<StyleDefinition> result = new ArrayList<>();
        for (StyleDefinition style : library.styles) {
            StyleDefinition copy = new StyleDefinition();
            copy.id = style.id;
            copy.name = style.name;
            copy.template = style.template;
            copy.parentStyle = style.parentStyle;
            copy.calibrated = style.calibrated;
            copy.enabled = style.enabled;
            copy.groupId = style.groupId;
            copy.tags = new ArrayList<>(style.tags);
            copy.version = style.version;
            copy.parts = copyParts(style.parts);
            copy.overriddenParts = new ArrayList<>(style.overriddenParts);
            copy.history = new ArrayList<>();
            if (style.history != null) {
                for (StyleVersion version : style.history) {
                    StyleVersion v = new StyleVersion();
                    v.version = version.version;
                    v.time = version.time;
                    v.note = version.note;
                    copy.history.add(v);
                }
            }
            result.add(copy);
        }
        return result;
    }
}
