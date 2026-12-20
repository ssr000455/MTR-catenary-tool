package org.mtr.catenarytool.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.client.gui.widget.ButtonWidget;
import net.minecraft.client.gui.widget.TextFieldWidget;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.mtr.catenarytool.assets.AssetLibrary;
import org.mtr.catenarytool.assets.AssetScanner;
import org.mtr.catenarytool.client.EditorState;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 样式资产库界面：部件资产、分类分组、标签、自定义样式与导入/归类工作流。
 */
public final class AssetLibraryScreen extends Screen {

    private static final int TAB_COUNT = 5;
    private static final int MARGIN = 10;
    private static final int TOP = 16;
    private static final int LIST_TOP = 138;
    private static final int ROW_H = 20;
    private static final String[] TAG_COLORS = {
            "#38BDF8", "#22C55E", "#F59E0B", "#EF4444", "#A78BFA",
            "#94A3B8", "#E5E7EB", "#6B7280", "#14B8A6", "#EC4899"
    };
    private static final String[] FILTERS = {"all", "pending", "favorite", "msd_standard", "local_import", "resource_pack"};
    private static final String[] SORTS = {"name", "type", "source", "favorite", "recent"};

    private final Screen parent;
    private final AssetLibrary library;
    private int tab;
    private int page;
    private String notice = "";
    private int noticeColor = MtrTechTheme.TEXT_SECONDARY;

    private final Set<String> selectedAssets = new LinkedHashSet<>();
    private long selectedGroupId = -1L;
    private long selectedTagId = -1L;
    private long selectedStyleId = -1L;
    private long targetGroupId = -1L;
    private long targetTagId = -1L;
    private long mergeTargetTagId = -1L;
    private int filterIndex;
    private int sortIndex;
    private long tagFilterId = -1L;
    private String search = "";
    private String groupNameInput = "";
    private String tagNameInput = "";
    private String styleNameInput = "";
    private String localBlockIdInput = "";
    private String localNameInput = "";
    private int localTypeIndex;
    private String localType = "auto";

    public AssetLibraryScreen(Screen parent) {
        super(Text.translatable("assets.mtr_catenary_tool.title"));
        this.parent = parent;
        this.library = AssetLibrary.get();
        AssetLibrary.StyleGroup def = library.defaultGroup();
        targetGroupId = def == null ? -1L : def.id;
        if (!library.tags.isEmpty()) {
            targetTagId = library.tags.get(0).id;
        }
    }

    private static String tr(String key, Object... args) {
        return Text.translatable(key, args).getString();
    }

    @Override
    protected void init() {
        int tabW = Math.max(52, (width - MARGIN * 2 - 8) / TAB_COUNT);
        for (int i = 0; i < TAB_COUNT; i++) {
            final int index = i;
            ButtonWidget button = ButtonWidget.builder(Text.translatable("assets.mtr_catenary_tool.tab." + tabKey(i)),
                    b -> {
                        if (tab != index) {
                            tab = index;
                            page = 0;
                            notice = "";
                            rebuild();
                        }
                    }).dimensions(MARGIN + i * (tabW + 2), TOP + 16, tabW, 18).build();
            button.active = index != tab;
            addDrawableChild(button);
        }
        int backW = 76;
        addDrawableChild(ButtonWidget.builder(Text.translatable("assets.mtr_catenary_tool.back"), b -> close())
                .dimensions(width - MARGIN - backW, TOP, backW, 16).build());
        switch (tab) {
            case 0 -> buildAssetsTab();
            case 1 -> buildGroupsTab();
            case 2 -> buildTagsTab();
            case 3 -> buildStylesTab();
            default -> buildWorkflowTab();
        }
    }

    private static String tabKey(int index) {
        return switch (index) {
            case 0 -> "assets";
            case 1 -> "groups";
            case 2 -> "tags";
            case 3 -> "styles";
            default -> "workflow";
        };
    }

    private void rebuild() {
        clearChildren();
        init();
    }

    private void setNotice(String message, int color) {
        notice = message == null ? "" : message;
        noticeColor = color;
    }

    private int maxRows() {
        return Math.max(1, (height - LIST_TOP - 28) / ROW_H);
    }

    private int listBottom() {
        return LIST_TOP + maxRows() * ROW_H;
    }

    private String trim(String text, int maxWidth) {
        if (text == null) {
            return "";
        }
        return textRenderer.getWidth(text) > maxWidth ? textRenderer.trimToWidth(text, maxWidth) : text;
    }

    private void addRowButton(int x, int y, int w, int h, String label, Runnable action) {
        addDrawableChild(ButtonWidget.builder(Text.literal(trim(label, Math.max(8, w - 8))), b -> action.run())
                .dimensions(x, y, w, h).build());
    }

    private void addSmallButton(int x, int y, int w, String labelKey, Runnable action, boolean active) {
        ButtonWidget button = ButtonWidget.builder(Text.translatable(labelKey), b -> action.run())
                .dimensions(x, y, w, 18).build();
        button.active = active;
        addDrawableChild(button);
    }

    // ---------------------------------------------------------------------
    // 部件库
    // ---------------------------------------------------------------------

    private void buildAssetsTab() {
        int y = 44;
        TextFieldWidget searchField = new TextFieldWidget(textRenderer, MARGIN, y, Math.max(60, width / 3), 18,
                Text.translatable("assets.mtr_catenary_tool.search"));
        searchField.setMaxLength(64);
        searchField.setText(search);
        searchField.setChangedListener(value -> {
            search = value;
            page = 0;
        });
        addDrawableChild(searchField);

        int x = MARGIN + Math.max(64, width / 3) + 4;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.scan", () -> {
            int added = AssetScanner.scanRegistry(library);
            setNotice(tr("assets.mtr_catenary_tool.notice_scan_done", added), MtrTechTheme.SUCCESS);
            rebuild();
        }, true);
        x += 74;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.clear_selection", () -> {
            selectedAssets.clear();
            rebuild();
        }, !selectedAssets.isEmpty());
        x += 74;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.select_page", () -> {
            for (AssetLibrary.AssetItem asset : pageAssets()) {
                selectedAssets.add(asset.blockId);
            }
            rebuild();
        }, true);

        y += 22;
        x = MARGIN;
        addSmallButton(x, y, 92, "assets.mtr_catenary_tool.sort." + SORTS[sortIndex], () -> {
            sortIndex = (sortIndex + 1) % SORTS.length;
            page = 0;
            rebuild();
        }, true);
        x += 96;
        addSmallButton(x, y, 100, "assets.mtr_catenary_tool.filter." + FILTERS[filterIndex], () -> {
            filterIndex = (filterIndex + 1) % FILTERS.length;
            page = 0;
            rebuild();
        }, true);
        x += 104;
        addSmallButton(x, y, 112, "assets.mtr_catenary_tool.batch_group_cycle", () -> {
            targetGroupId = nextGroupId(targetGroupId);
            rebuild();
        }, true);
        x += 116;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.batch_group", () -> {
            int count = 0;
            for (String blockId : selectedAssets) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    library.setAssetGroup(asset, targetGroupId);
                    count++;
                }
            }
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_batch_group", count), MtrTechTheme.SUCCESS);
            rebuild();
        }, !selectedAssets.isEmpty());

        y += 22;
        x = MARGIN;
        addSmallButton(x, y, 112, "assets.mtr_catenary_tool.batch_tag_cycle", () -> {
            targetTagId = nextTagId(targetTagId);
            rebuild();
        }, true);
        x += 116;
        addSmallButton(x, y, 62, "assets.mtr_catenary_tool.batch_tag_add", () -> {
            int count = 0;
            for (String blockId : selectedAssets) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    library.addTagToAsset(asset, targetTagId);
                    count++;
                }
            }
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_batch_tag_add", count), MtrTechTheme.SUCCESS);
            rebuild();
        }, !selectedAssets.isEmpty());
        x += 66;
        addSmallButton(x, y, 66, "assets.mtr_catenary_tool.batch_tag_remove", () -> {
            int count = 0;
            for (String blockId : selectedAssets) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    library.removeTagFromAsset(asset, targetTagId);
                    count++;
                }
            }
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_batch_tag_remove", count), MtrTechTheme.SUCCESS);
            rebuild();
        }, !selectedAssets.isEmpty());
        x += 70;
        addSmallButton(x, y, 84, "assets.mtr_catenary_tool.batch_suggest_tags", () -> {
            int count = 0;
            for (String blockId : selectedAssets) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    for (long tagId : library.suggestTags(asset)) {
                        library.addTagToAsset(asset, tagId);
                    }
                    count++;
                }
            }
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_batch_tags", count), MtrTechTheme.SUCCESS);
            rebuild();
        }, !selectedAssets.isEmpty());
        x += 88;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.batch_review", () -> {
            int count = 0;
            for (String blockId : selectedAssets) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    asset.pendingClassification = false;
                    count++;
                }
            }
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_batch_review", count), MtrTechTheme.SUCCESS);
            rebuild();
        }, !selectedAssets.isEmpty());

        y += 22;
        addSmallButton(MARGIN, y, 132, "assets.mtr_catenary_tool.batch_tag_filter_cycle", () -> {
            tagFilterId = nextTagFilterId();
            page = 0;
            rebuild();
        }, true);

        List<AssetLibrary.AssetItem> assets = filteredAssets();
        int pages = Math.max(1, (assets.size() + maxRows() - 1) / maxRows());
        page = Math.max(0, Math.min(page, pages - 1));
        int start = page * maxRows();
        int rowY = LIST_TOP;
        for (int i = start; i < assets.size() && i < start + maxRows(); i++) {
            AssetLibrary.AssetItem asset = assets.get(i);
            final AssetLibrary.AssetItem current = asset;
            boolean selected = selectedAssets.contains(asset.blockId);
            String summary = summaryOf(asset);
            int favW = 24;
            addRowButton(MARGIN, rowY, width - MARGIN * 2 - favW - 2, ROW_H - 2,
                    (selected ? "[x] " : "[ ] ") + summary, () -> {
                        if (!selectedAssets.remove(current.blockId)) {
                            selectedAssets.add(current.blockId);
                        }
                        rebuild();
                    });
            addDrawableChild(ButtonWidget.builder(Text.literal(asset.favorite ? "★" : "☆"), b -> {
                library.toggleFavorite(current);
                library.save();
                rebuild();
            }).dimensions(width - MARGIN - favW, rowY, favW, ROW_H - 2).build());
            rowY += ROW_H;
        }
        addPager(pages);
    }

    private String summaryOf(AssetLibrary.AssetItem asset) {
        String tags = library.tagNames(asset.tags);
        return tr("assets.mtr_catenary_tool.asset_summary_line",
                asset.name, asset.blockId,
                tr(asset.sourceEnum().translationKey()),
                tr("assets.mtr_catenary_tool.type." + asset.type),
                tr(asset.pendingClassification
                        ? "assets.mtr_catenary_tool.pending"
                        : "assets.mtr_catenary_tool.classified"),
                library.groupDisplayName(asset.groupId),
                tags);
    }

    private List<AssetLibrary.AssetItem> filteredAssets() {
        String filter = FILTERS[filterIndex];
        String source = null;
        String type = null;
        boolean pending = false;
        boolean favorite = false;
        if ("pending".equals(filter)) {
            pending = true;
        } else if ("favorite".equals(filter)) {
            favorite = true;
        } else if ("msd_standard".equals(filter) || "local_import".equals(filter) || "resource_pack".equals(filter)) {
            source = filter;
        }
        List<AssetLibrary.AssetItem> result = library.filteredAssets(search, source, type, pending, favorite,
                -1L, tagFilterId);
        String sort = SORTS[sortIndex];
        switch (sort) {
            case "type" -> result.sort(Comparator.comparing(a -> a.type == null ? "" : a.type));
            case "source" -> result.sort(Comparator.comparing(a -> a.source == null ? "" : a.source));
            case "favorite" -> result.sort((a, b) -> Boolean.compare(b.favorite, a.favorite));
            case "recent" -> result.sort((a, b) -> Long.compare(b.lastUsed, a.lastUsed));
            default -> result.sort(Comparator.comparing(a -> a.name == null ? "" : a.name.toLowerCase()));
        }
        return result;
    }

    private List<AssetLibrary.AssetItem> pageAssets() {
        List<AssetLibrary.AssetItem> assets = filteredAssets();
        int pages = Math.max(1, (assets.size() + maxRows() - 1) / maxRows());
        page = Math.max(0, Math.min(page, pages - 1));
        int start = page * maxRows();
        return assets.subList(start, Math.min(assets.size(), start + maxRows()));
    }

    private void addPager(int pages) {
        int y = height - 22;
        int w = 64;
        ButtonWidget prev = ButtonWidget.builder(Text.translatable("assets.mtr_catenary_tool.prev"), b -> {
            page = Math.max(0, page - 1);
            rebuild();
        }).dimensions(width - MARGIN - w * 2 - 60, y, w, 18).build();
        prev.active = page > 0;
        addDrawableChild(prev);
        ButtonWidget next = ButtonWidget.builder(Text.translatable("assets.mtr_catenary_tool.next"), b -> {
            page = Math.min(pages - 1, page + 1);
            rebuild();
        }).dimensions(width - MARGIN - w, y, w, 18).build();
        next.active = page < pages - 1;
        addDrawableChild(next);
    }

    private long nextTagFilterId() {
        List<Long> ids = new ArrayList<>();
        ids.add(-1L);
        for (AssetLibrary.AssetTag tag : library.tags) {
            ids.add(tag.id);
        }
        int index = ids.indexOf(tagFilterId);
        return ids.get((index + 1) % ids.size());
    }

    private long nextGroupId(long current) {
        List<Long> ids = new ArrayList<>();
        ids.add(-1L);
        for (AssetLibrary.StyleGroup group : library.groups) {
            ids.add(group.id);
        }
        int index = ids.indexOf(current);
        return ids.get((index + 1) % ids.size());
    }

    private long nextTagId(long current) {
        if (library.tags.isEmpty()) {
            return -1L;
        }
        int index = -1;
        for (int i = 0; i < library.tags.size(); i++) {
            if (library.tags.get(i).id == current) {
                index = i;
                break;
            }
        }
        return library.tags.get((index + 1) % library.tags.size()).id;
    }

    // ---------------------------------------------------------------------
    // 分类分组
    // ---------------------------------------------------------------------

    private void buildGroupsTab() {
        int y = 44;
        if (selectedGroupId <= 0L || library.findGroup(selectedGroupId) == null) {
            AssetLibrary.StyleGroup def = library.defaultGroup();
            selectedGroupId = def == null ? -1L : def.id;
        }
        TextFieldWidget nameField = new TextFieldWidget(textRenderer, MARGIN, y, 140, 18,
                Text.translatable("assets.mtr_catenary_tool.group_name"));
        nameField.setMaxLength(48);
        nameField.setText(groupNameInput);
        nameField.setChangedListener(value -> groupNameInput = value);
        addDrawableChild(nameField);
        int x = MARGIN + 144;
        addSmallButton(x, y, 78, "assets.mtr_catenary_tool.group_create", () -> {
            AssetLibrary.StyleGroup group = library.addGroup(groupNameInput, -1L);
            if (group == null) {
                setNotice(tr("assets.mtr_catenary_tool.notice_group_failed"), MtrTechTheme.WARNING);
            } else {
                selectedGroupId = group.id;
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_group_created"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, true);
        x += 82;
        addSmallButton(x, y, 92, "assets.mtr_catenary_tool.group_add_child", () -> {
            AssetLibrary.StyleGroup group = library.addGroup(groupNameInput, selectedGroupId);
            if (group == null) {
                setNotice(tr("assets.mtr_catenary_tool.notice_group_failed"), MtrTechTheme.WARNING);
            } else {
                selectedGroupId = group.id;
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_group_created"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedGroupId > 0L);
        x += 96;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.group_rename", () -> {
            if (library.renameGroup(selectedGroupId, groupNameInput)) {
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_group_renamed"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedGroupId > 0L);
        x += 74;
        addSmallButton(x, y, 74, "assets.mtr_catenary_tool.group_parent_prev", () -> {
            library.cycleGroupParent(selectedGroupId, false);
            library.save();
            rebuild();
        }, selectedGroupId > 0L);
        x += 78;
        addSmallButton(x, y, 74, "assets.mtr_catenary_tool.group_parent_next", () -> {
            library.cycleGroupParent(selectedGroupId, true);
            library.save();
            rebuild();
        }, selectedGroupId > 0L);

        y += 22;
        x = MARGIN;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.group_up", () -> {
            library.moveGroup(selectedGroupId, -1);
            library.save();
            rebuild();
        }, selectedGroupId > 0L);
        x += 74;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.group_down", () -> {
            library.moveGroup(selectedGroupId, 1);
            library.save();
            rebuild();
        }, selectedGroupId > 0L);
        x += 74;
        addSmallButton(x, y, 84, "assets.mtr_catenary_tool.group_toggle", () -> {
            AssetLibrary.StyleGroup group = library.findGroup(selectedGroupId);
            if (group != null) {
                library.setGroupEnabled(selectedGroupId, !group.enabled);
                library.save();
            }
            rebuild();
        }, selectedGroupId > 0L);
        x += 88;
        addSmallButton(x, y, 84, "assets.mtr_catenary_tool.group_set_default", () -> {
            if (library.setDefaultGroup(selectedGroupId)) {
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_group_default"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedGroupId > 0L);
        x += 88;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.group_delete", () -> {
            if (library.deleteGroup(selectedGroupId)) {
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_group_deleted"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedGroupId > 0L);

        List<AssetLibrary.StyleGroup> groups = library.orderedGroups();
        int pages = Math.max(1, (groups.size() + maxRows() - 1) / maxRows());
        page = Math.max(0, Math.min(page, pages - 1));
        int start = page * maxRows();
        int rowY = LIST_TOP;
        for (int i = start; i < groups.size() && i < start + maxRows(); i++) {
            AssetLibrary.StyleGroup group = groups.get(i);
            final long groupId = group.id;
            String indent = "  ".repeat(Math.min(8, library.groupDepth(group.id)));
            String label = indent + group.displayName()
                    + (group.id == selectedGroupId ? "  *" : "")
                    + (group.enabled ? "  " + tr("assets.mtr_catenary_tool.status_enabled")
                    : "  " + tr("assets.mtr_catenary_tool.status_disabled"))
                    + (group.defaultGroup ? "  " + tr("assets.mtr_catenary_tool.status_default") : "");
            addRowButton(MARGIN, rowY, width - MARGIN * 2, ROW_H - 2, label, () -> {
                selectedGroupId = groupId;
                rebuild();
            });
            rowY += ROW_H;
        }
        addPager(pages);
    }

    // ---------------------------------------------------------------------
    // 标签
    // ---------------------------------------------------------------------

    private void buildTagsTab() {
        int y = 44;
        if (selectedTagId <= 0L || library.findTag(selectedTagId) == null) {
            selectedTagId = library.tags.isEmpty() ? -1L : library.tags.get(0).id;
        }
        TextFieldWidget nameField = new TextFieldWidget(textRenderer, MARGIN, y, 130, 18,
                Text.translatable("assets.mtr_catenary_tool.tag_name"));
        nameField.setMaxLength(32);
        nameField.setText(tagNameInput);
        nameField.setChangedListener(value -> tagNameInput = value);
        addDrawableChild(nameField);
        int x = MARGIN + 134;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.tag_create", () -> {
            AssetLibrary.AssetTag tag = library.addTag(tagNameInput, TAG_COLORS[library.tags.size() % TAG_COLORS.length]);
            if (tag == null) {
                setNotice(tr("assets.mtr_catenary_tool.notice_group_failed"), MtrTechTheme.WARNING);
            } else {
                selectedTagId = tag.id;
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_tag_created"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, true);
        x += 74;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.tag_rename", () -> {
            if (library.renameTag(selectedTagId, tagNameInput)) {
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_tag_renamed"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedTagId > 0L);
        x += 74;
        addSmallButton(x, y, 80, "assets.mtr_catenary_tool.tag_color_cycle", () -> {
            AssetLibrary.AssetTag tag = library.findTag(selectedTagId);
            if (tag != null) {
                int index = 0;
                for (int i = 0; i < TAG_COLORS.length; i++) {
                    if (TAG_COLORS[i].equalsIgnoreCase(tag.color)) {
                        index = (i + 1) % TAG_COLORS.length;
                        break;
                    }
                }
                library.setTagColor(selectedTagId, TAG_COLORS[index]);
                library.save();
            }
            rebuild();
        }, selectedTagId > 0L);
        y += 22;
        x = MARGIN;
        addSmallButton(x, y, 108, "assets.mtr_catenary_tool.tag_merge_target", () -> {
            mergeTargetTagId = nextTagId(mergeTargetTagId);
            rebuild();
        }, library.tags.size() > 1);
        x += 112;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.tag_merge", () -> {
            if (library.mergeTag(selectedTagId, mergeTargetTagId)) {
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_tag_merged"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, library.tags.size() > 1 && mergeTargetTagId != selectedTagId);
        x += 74;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.tag_delete", () -> {
            if (library.deleteTag(selectedTagId)) {
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_tag_deleted"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedTagId > 0L);

        List<AssetLibrary.AssetTag> tags = library.tags;
        int pages = Math.max(1, (tags.size() + maxRows() - 1) / maxRows());
        page = Math.max(0, Math.min(page, pages - 1));
        int start = page * maxRows();
        int rowY = LIST_TOP;
        for (int i = start; i < tags.size() && i < start + maxRows(); i++) {
            AssetLibrary.AssetTag tag = tags.get(i);
            final long tagId = tag.id;
            String label = (tag.id == selectedTagId ? "* " : "  ") + tag.displayName()
                    + "  " + tr("assets.mtr_catenary_tool.tag_color_value", tag.color)
                    + "  #" + tag.id;
            addRowButton(MARGIN, rowY, width - MARGIN * 2, ROW_H - 2, label, () -> {
                selectedTagId = tagId;
                rebuild();
            });
            rowY += ROW_H;
        }
        addPager(pages);
    }

    // ---------------------------------------------------------------------
    // 样式
    // ---------------------------------------------------------------------

    private void buildStylesTab() {
        int y = 44;
        TextFieldWidget nameField = new TextFieldWidget(textRenderer, MARGIN, y, 150, 18,
                Text.translatable("assets.mtr_catenary_tool.style_name"));
        nameField.setMaxLength(48);
        nameField.setText(styleNameInput);
        nameField.setChangedListener(value -> styleNameInput = value);
        addDrawableChild(nameField);
        int x = MARGIN + 154;
        addSmallButton(x, y, 96, "assets.mtr_catenary_tool.style_from_current", () -> {
            AssetLibrary.StyleDefinition style = library.createStyleFromCurrent(styleNameInput,
                    EditorState.styleTemplateOf(EditorState.getStyleId()));
            selectedStyleId = style.id;
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_style_created"), MtrTechTheme.SUCCESS);
            rebuild();
        }, true);
        x += 100;
        addSmallButton(x, y, 100, "assets.mtr_catenary_tool.style_from_assets", () -> {
            List<AssetLibrary.AssetItem> selected = new ArrayList<>();
            for (String blockId : selectedAssets) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    selected.add(asset);
                }
            }
            AssetLibrary.StyleDefinition style = library.createStyleFromAssets(styleNameInput,
                    EditorState.styleTemplateOf(EditorState.getStyleId()), selected);
            selectedStyleId = style.id;
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_style_created"), MtrTechTheme.SUCCESS);
            rebuild();
        }, !selectedAssets.isEmpty());
        x += 104;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.style_derive", () -> {
            AssetLibrary.StyleDefinition style = library.deriveStyle(selectedStyleId, styleNameInput);
            if (style == null) {
                setNotice(tr("assets.mtr_catenary_tool.notice_style_select_first"), MtrTechTheme.WARNING);
            } else {
                selectedStyleId = style.id;
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_style_derived"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedStyleId > 0L);
        x += 74;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.style_duplicate", () -> {
            AssetLibrary.StyleDefinition style = library.duplicateStyle(selectedStyleId, styleNameInput);
            if (style == null) {
                setNotice(tr("assets.mtr_catenary_tool.notice_style_select_first"), MtrTechTheme.WARNING);
            } else {
                selectedStyleId = style.id;
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_style_duplicated"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedStyleId > 0L);

        y += 22;
        x = MARGIN;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.style_rename", () -> {
            if (library.renameStyle(selectedStyleId, styleNameInput)) {
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_style_renamed"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedStyleId > 0L);
        x += 74;
        addSmallButton(x, y, 84, "assets.mtr_catenary_tool.style_cycle_template", () -> {
            AssetLibrary.StyleDefinition style = library.findStyle(selectedStyleId);
            if (style != null) {
                int index = CatenaryConfig.TEMPLATE_IDS.indexOf(style.template);
                String next = CatenaryConfig.TEMPLATE_IDS.get((index + 1) % CatenaryConfig.TEMPLATE_IDS.size());
                library.setStyleTemplate(selectedStyleId, next);
                library.save();
            }
            rebuild();
        }, selectedStyleId > 0L);
        x += 88;
        addSmallButton(x, y, 84, "assets.mtr_catenary_tool.style_cycle_group", () -> {
            AssetLibrary.StyleDefinition style = library.findStyle(selectedStyleId);
            if (style != null) {
                library.setStyleGroup(selectedStyleId, nextGroupId(style.groupId));
                library.save();
            }
            rebuild();
        }, selectedStyleId > 0L);
        x += 88;
        addSmallButton(x, y, 84, "assets.mtr_catenary_tool.style_toggle_enabled", () -> {
            AssetLibrary.StyleDefinition style = library.findStyle(selectedStyleId);
            if (style != null) {
                library.setStyleEnabled(selectedStyleId, !style.enabled);
                library.save();
            }
            rebuild();
        }, selectedStyleId > 0L);
        x += 88;
        addSmallButton(x, y, 92, "assets.mtr_catenary_tool.style_toggle_calibrated", () -> {
            AssetLibrary.StyleDefinition style = library.findStyle(selectedStyleId);
            if (style != null) {
                library.setStyleCalibrated(selectedStyleId, !style.calibrated);
                library.save();
            }
            rebuild();
        }, selectedStyleId > 0L);

        y += 22;
        x = MARGIN;
        addSmallButton(x, y, 86, "assets.mtr_catenary_tool.style_calibrate", () -> {
            AssetLibrary.StyleDefinition style = library.findStyle(selectedStyleId);
            if (style == null) {
                setNotice(tr("assets.mtr_catenary_tool.notice_style_select_first"), MtrTechTheme.WARNING);
                rebuild();
                return;
            }
            final long styleId = style.id;
            List<CatenaryConfig.MsdPart> editable = AssetLibrary.copyParts(library.resolveParts(style));
            if (client != null) {
                client.setScreen(new AnchorCalibrationScreen(this, editable, null,
                        Text.translatable("assets.mtr_catenary_tool.calibrate_title", style.name),
                        () -> {
                        },
                        newParts -> {
                            library.updateStyleParts(styleId, newParts, true, "calibrated");
                            library.save();
                        }));
            }
        }, selectedStyleId > 0L);
        x += 90;
        addSmallButton(x, y, 84, "assets.mtr_catenary_tool.style_reset_default", () -> {
            if (library.resetStyleToDefault(selectedStyleId)) {
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_style_reset"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedStyleId > 0L);
        x += 88;
        addSmallButton(x, y, 70, "assets.mtr_catenary_tool.style_delete", () -> {
            if (library.deleteStyle(selectedStyleId)) {
                selectedStyleId = -1L;
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_style_deleted"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, selectedStyleId > 0L);
        x += 74;
        addSmallButton(x, y, 80, "assets.mtr_catenary_tool.style_export", () -> {
            if (library.exportLibrary()) {
                setNotice(tr("assets.mtr_catenary_tool.notice_exported"), MtrTechTheme.SUCCESS);
            } else {
                setNotice(tr("assets.mtr_catenary_tool.notice_export_failed"), MtrTechTheme.WARNING);
            }
            rebuild();
        }, true);
        x += 84;
        addSmallButton(x, y, 80, "assets.mtr_catenary_tool.style_import", () -> {
            AssetLibrary.ImportResult result = library.importLibrary();
            if (result.success) {
                setNotice(tr("assets.mtr_catenary_tool.notice_imported",
                        result.assetsAdded, result.tagsAdded, result.groupsAdded, result.stylesAdded),
                        MtrTechTheme.SUCCESS);
            } else {
                setNotice(result.error, MtrTechTheme.WARNING);
            }
            rebuild();
        }, true);

        y += 22;
        addSmallButton(MARGIN, y, 132, "assets.mtr_catenary_tool.style_from_target", () -> {
            long tag = targetTagId > 0L ? targetTagId : -1L;
            long group = tag > 0L ? -1L : targetGroupIdOrDefault();
            List<AssetLibrary.AssetItem> assets = library.filteredAssets(null, null, null, false, false, group, tag);
            if (assets.isEmpty()) {
                setNotice(tr("assets.mtr_catenary_tool.notice_no_assets"), MtrTechTheme.WARNING);
            } else {
                AssetLibrary.StyleDefinition style = library.createStyleFromAssets(styleNameInput,
                        EditorState.styleTemplateOf(EditorState.getStyleId()), assets);
                selectedStyleId = style.id;
                library.save();
                setNotice(tr("assets.mtr_catenary_tool.notice_style_created"), MtrTechTheme.SUCCESS);
            }
            rebuild();
        }, true);

        List<AssetLibrary.StyleDefinition> styles = new ArrayList<>(library.styles);
        styles.sort(Comparator.comparingLong(s -> s.id));
        int pages = Math.max(1, (styles.size() + maxRows() - 1) / maxRows());
        page = Math.max(0, Math.min(page, pages - 1));
        int start = page * maxRows();
        int rowY = LIST_TOP;
        for (int i = start; i < styles.size() && i < start + maxRows(); i++) {
            AssetLibrary.StyleDefinition style = styles.get(i);
            final long styleId = style.id;
            String parentName = style.parentStyle == null || style.parentStyle.isEmpty()
                    ? "-" : library.styleDisplayName(style.parentStyle);
            String label = (style.id == selectedStyleId ? "* " : "  ") + style.name
                    + "  " + tr("assets.mtr_catenary_tool.style_row",
                    tr("template.mtr_catenary_tool." + style.template),
                    library.groupDisplayName(style.groupId),
                    parentName,
                    tr(style.calibrated
                            ? "assets.mtr_catenary_tool.status_calibrated"
                            : "assets.mtr_catenary_tool.status_uncalibrated"),
                    tr(style.enabled
                            ? "assets.mtr_catenary_tool.status_enabled"
                            : "assets.mtr_catenary_tool.status_disabled"),
                    style.version);
            addRowButton(MARGIN, rowY, width - MARGIN * 2, ROW_H - 2, label, () -> {
                selectedStyleId = styleId;
                rebuild();
            });
            rowY += ROW_H;
        }
        addPager(pages);
    }

    private long targetGroupIdOrDefault() {
        if (library.findGroup(targetGroupId) != null) {
            return targetGroupId;
        }
        AssetLibrary.StyleGroup def = library.defaultGroup();
        targetGroupId = def == null ? -1L : def.id;
        return targetGroupId;
    }

    // ---------------------------------------------------------------------
    // 导入与归类工作流
    // ---------------------------------------------------------------------

    private void buildWorkflowTab() {
        int y = 44;
        addSmallButton(MARGIN, y, 78, "assets.mtr_catenary_tool.scan", () -> {
            int added = AssetScanner.scanRegistry(library);
            setNotice(tr("assets.mtr_catenary_tool.notice_scan_done", added), MtrTechTheme.SUCCESS);
            rebuild();
        }, true);
        addSmallButton(MARGIN + 82, y, 82, "assets.mtr_catenary_tool.batch_review", () -> {
            int count = 0;
            for (String blockId : selectedAssets) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    asset.pendingClassification = false;
                    count++;
                }
            }
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_batch_review", count), MtrTechTheme.SUCCESS);
            rebuild();
        }, !selectedAssets.isEmpty());
        addSmallButton(MARGIN + 168, y, 82, "assets.mtr_catenary_tool.batch_pending", () -> {
            int count = 0;
            for (String blockId : selectedAssets) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    asset.pendingClassification = true;
                    count++;
                }
            }
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_batch_pending", count), MtrTechTheme.SUCCESS);
            rebuild();
        }, !selectedAssets.isEmpty());
        addSmallButton(MARGIN + 254, y, 92, "assets.mtr_catenary_tool.batch_group_cycle", () -> {
            targetGroupId = nextGroupId(targetGroupId);
            rebuild();
        }, true);
        addSmallButton(MARGIN + 350, y, 70, "assets.mtr_catenary_tool.batch_group", () -> {
            int count = 0;
            for (String blockId : selectedAssets) {
                AssetLibrary.AssetItem asset = library.findAsset(blockId);
                if (asset != null) {
                    library.setAssetGroup(asset, targetGroupId);
                    count++;
                }
            }
            library.save();
            setNotice(tr("assets.mtr_catenary_tool.notice_batch_group", count), MtrTechTheme.SUCCESS);
            rebuild();
        }, !selectedAssets.isEmpty());

        y += 22;
        TextFieldWidget blockField = new TextFieldWidget(textRenderer, MARGIN, y, 140, 18,
                Text.translatable("assets.mtr_catenary_tool.local_block_id"));
        blockField.setMaxLength(96);
        blockField.setText(localBlockIdInput);
        blockField.setChangedListener(value -> localBlockIdInput = value);
        addDrawableChild(blockField);
        TextFieldWidget nameField = new TextFieldWidget(textRenderer, MARGIN + 144, y, 120, 18,
                Text.translatable("assets.mtr_catenary_tool.local_name"));
        nameField.setMaxLength(64);
        nameField.setText(localNameInput);
        nameField.setChangedListener(value -> localNameInput = value);
        addDrawableChild(nameField);
        int x = MARGIN + 268;
        addSmallButton(x, y, 84, "assets.mtr_catenary_tool.local_type", () -> {
            localTypeIndex = (localTypeIndex + 1) % (AssetLibrary.PART_TYPES.size() + 1);
            localType = localTypeIndex == 0 ? "auto" : AssetLibrary.PART_TYPES.get(localTypeIndex - 1);
            rebuild();
        }, true);
        x += 88;
        addSmallButton(x, y, 78, "assets.mtr_catenary_tool.local_add", () -> {
            String type = "auto".equals(localType) ? "" : localType;
            AssetLibrary.AssetItem added = AssetScanner.addLocalImport(library, localBlockIdInput, localNameInput, type);
            if (added == null) {
                setNotice(tr("assets.mtr_catenary_tool.notice_asset_exists"), MtrTechTheme.WARNING);
            } else {
                setNotice(tr("assets.mtr_catenary_tool.notice_local_added"), MtrTechTheme.SUCCESS);
                selectedAssets.add(added.blockId);
            }
            rebuild();
        }, true);
        x += 82;
        addSmallButton(x, y, 78, "assets.mtr_catenary_tool.style_export", () -> {
            if (library.exportLibrary()) {
                setNotice(tr("assets.mtr_catenary_tool.notice_exported"), MtrTechTheme.SUCCESS);
            } else {
                setNotice(tr("assets.mtr_catenary_tool.notice_export_failed"), MtrTechTheme.WARNING);
            }
            rebuild();
        }, true);
        x += 82;
        addSmallButton(x, y, 78, "assets.mtr_catenary_tool.style_import", () -> {
            AssetLibrary.ImportResult result = library.importLibrary();
            if (result.success) {
                setNotice(tr("assets.mtr_catenary_tool.notice_imported",
                        result.assetsAdded, result.tagsAdded, result.groupsAdded, result.stylesAdded),
                        MtrTechTheme.SUCCESS);
            } else {
                setNotice(result.error, MtrTechTheme.WARNING);
            }
            rebuild();
        }, true);

        List<AssetLibrary.AssetItem> pending = library.filteredAssets(null, null, null, true, false, -1L, -1L);
        int pages = Math.max(1, (pending.size() + maxRows() - 1) / maxRows());
        page = Math.max(0, Math.min(page, pages - 1));
        int start = page * maxRows();
        int rowY = LIST_TOP;
        for (int i = start; i < pending.size() && i < start + maxRows(); i++) {
            AssetLibrary.AssetItem asset = pending.get(i);
            final AssetLibrary.AssetItem current = asset;
            boolean selected = selectedAssets.contains(asset.blockId);
            addRowButton(MARGIN, rowY, width - MARGIN * 2, ROW_H - 2,
                    (selected ? "[x] " : "[ ] ") + summaryOf(asset), () -> {
                        if (!selectedAssets.remove(current.blockId)) {
                            selectedAssets.add(current.blockId);
                        }
                        rebuild();
                    });
            rowY += ROW_H;
        }
        addPager(pages);
    }

    // ---------------------------------------------------------------------
    // 渲染与关闭
    // ---------------------------------------------------------------------

    @Override
    public void renderBackground(DrawContext context) {
        context.fill(0, 0, width, height, MtrTechTheme.BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);
        context.drawTextWithShadow(textRenderer, title, MARGIN, TOP - 2, MtrTechTheme.TEXT_PRIMARY);
        String selectedInfo = tr("assets.mtr_catenary_tool.selected_count", selectedAssets.size())
                + "  " + tr("assets.mtr_catenary_tool.target_group", library.groupDisplayName(targetGroupIdOrDefault()))
                + "  " + tr("assets.mtr_catenary_tool.target_tag",
                library.findTag(targetTagId) == null ? "-" : library.findTag(targetTagId).displayName())
                + (tab == 3 ? "  " + tr("assets.mtr_catenary_tool.group_parent_now",
                library.groupDisplayName(library.findStyle(selectedStyleId) == null
                        ? -1L : library.findStyle(selectedStyleId).groupId)) : "");
        context.drawTextWithShadow(textRenderer, trim(selectedInfo, width - MARGIN * 2),
                MARGIN, 88, MtrTechTheme.TEXT_SECONDARY);
        if (tab == 0) {
            context.drawTextWithShadow(textRenderer, tr("assets.mtr_catenary_tool.query",
                    trim(search, 120)) + "  " + tr("assets.mtr_catenary_tool.tag_filter_now",
                    library.findTag(tagFilterId) == null ? "-" : library.findTag(tagFilterId).displayName()),
                    MARGIN, 102, MtrTechTheme.TEXT_SECONDARY);
        } else if (tab == 1) {
            context.drawTextWithShadow(textRenderer, tr("assets.mtr_catenary_tool.group_parent_now",
                    library.groupDisplayName(selectedGroupId > 0L && library.findGroup(selectedGroupId) != null
                            ? library.findGroup(selectedGroupId).parentId : -1L)),
                    MARGIN, 102, MtrTechTheme.TEXT_SECONDARY);
        } else if (tab == 2) {
            AssetLibrary.AssetTag mergeTag = library.findTag(mergeTargetTagId);
            context.drawTextWithShadow(textRenderer, tr("assets.mtr_catenary_tool.tag_merge_target_now",
                    mergeTag == null ? "-" : mergeTag.displayName()), MARGIN, 102, MtrTechTheme.TEXT_SECONDARY);
        } else if (tab == 3) {
            context.drawTextWithShadow(textRenderer, trim(styleDetail(), width - MARGIN * 2),
                    MARGIN, 102, MtrTechTheme.TEXT_SECONDARY);
        } else {
            context.drawTextWithShadow(textRenderer, tr("assets.mtr_catenary_tool.local_type_value",
                    "auto".equals(localType) ? tr("assets.mtr_catenary_tool.type.auto")
                            : tr("assets.mtr_catenary_tool.type." + localType)),
                    MARGIN, 102, MtrTechTheme.TEXT_SECONDARY);
        }
        if (!notice.isEmpty()) {
            context.drawTextWithShadow(textRenderer, trim(notice, width - MARGIN * 2),
                    MARGIN, listBottom() + 6, noticeColor);
        }
    }

    private String styleDetail() {
        AssetLibrary.StyleDefinition style = library.findStyle(selectedStyleId);
        if (style == null) {
            return tr("assets.mtr_catenary_tool.styles_hint");
        }
        StringBuilder parts = new StringBuilder();
        for (CatenaryConfig.MsdPart part : library.resolveParts(style)) {
            if (part == null) {
                continue;
            }
            if (parts.length() > 0) {
                parts.append(", ");
            }
            parts.append(part.id).append('=').append(part.primaryBlockId() == null ? "-" : part.primaryBlockId());
        }
        String lastNote = style.history == null || style.history.isEmpty()
                ? "-" : style.history.get(style.history.size() - 1).note;
        return tr("assets.mtr_catenary_tool.style_history_now", style.version, lastNote, parts.toString());
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ENTER || keyCode == GLFW.GLFW_KEY_KP_ENTER) {
            rebuild();
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        library.save();
        if (client != null) {
            client.setScreen(parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }
}
