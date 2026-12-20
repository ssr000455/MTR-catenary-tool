package org.mtr.catenarytool.client.screen;

import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.Heightmap;
import org.lwjgl.glfw.GLFW;
import org.mtr.catenarytool.client.ClientGeneration;
import org.mtr.catenarytool.client.ClientHooks;
import org.mtr.catenarytool.client.EditorState;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 全屏俯视编辑器：科技风自绘 UI、方块悬停拾取、两点生成有色路径、右键上下文菜单。
 */
public final class EditorScreen extends Screen {

    private static final int TOOLBAR_H = 32;
    private static final int TOP_H = 44;
    private static final int GAP = 2;

    private final Screen parent;
    private boolean leftCollapsed;
    private boolean rightCollapsed;
    private int topH;
    private int leftW;
    private int rightW;
    private int viewX;
    private int viewY;
    private int viewW;
    private int viewH;
    private int toolbarTop;
    private int centerX;
    private int centerZ;
    private double scale = 4.0;
    private boolean viewInitialized;
    private double mouseX;
    private double mouseY;

    private long selectedNodeSegmentId = -1;
    private long selectedNodeId = -1;

    private boolean boxSelecting;
    private boolean boxShift;
    private int boxStartScreenX;
    private int boxStartScreenY;
    private double boxStartWorldX;
    private double boxStartWorldZ;
    private int boxCurrentX;
    private int boxCurrentY;

    private boolean panning;
    private boolean panWasRight;
    private double panStartCenterX;
    private double panStartCenterZ;
    private int panStartScreenX;
    private int panStartScreenY;
    private int rightPressX;
    private int rightPressY;

    private boolean nodeDragging;
    private long dragSegmentId = -1;
    private long dragNodeId = -1;
    private double dragNodeX;
    private double dragNodeY;
    private double dragNodeZ;
    private double dragNodeYaw;
    private double dragNodePitch;
    private double dragNodeStartX;
    private double dragNodeStartZ;
    private boolean dragHistoryPushed;
    private boolean dragMoved;
    private int dragStartScreenX;
    private int dragStartScreenY;

    private boolean clearConfirmPending;
    private long clearConfirmUntil;

    private boolean pendingPoint;
    private double pendingX;
    private double pendingY;
    private double pendingZ;
    private long pendingContinueSegmentId = -1;
    private long pendingContinueNodeId = -1;

    private boolean supportDragging;
    private long dragSupportSegmentId = -1;
    private int dragSupportIndex = -1;
    private double dragSupportBaseOffsetX;
    private double dragSupportBaseOffsetY;
    private double dragSupportBaseOffsetZ;
    private double dragSupportYawOffset;
    private double dragSupportStartWorldX;
    private double dragSupportStartWorldZ;
    private boolean dragSupportMoved;
    private boolean dragSupportHistoryPushed;
    private boolean dragSupportLocked;
    private long dragSupportStartScreenX;
    private long dragSupportStartScreenY;
    private EditorState.Support hoverSupport;

    private boolean menuOpen;
    private long menuSegmentId = -1;
    private int menuX;
    private int menuY;
    private int menuW = 116;
    private int menuItemH = 30;
    private final List<MenuEntry> menuEntries = new ArrayList<>();

    private int hoverBlockX;
    private int hoverBlockY;
    private int hoverBlockZ;
    private boolean hoverValid;
    private String hoverBlockName = "";

    private boolean cameraSaved;
    private float oldPitch;
    private float oldYaw;

    private final List<UiButton> buttons = new ArrayList<>();
    private boolean leftButtonDown;
    private boolean rightButtonDown;
    private long leftPressStart;
    private int leftPressX;
    private int leftPressY;
    private boolean leftMoved;
    private boolean longPressFired;
    private boolean gestureActive;
    private long gestureSegmentId = -1L;
    private double gestureStartX;
    private double gestureStartY;
    private double gestureBaseBulge;
    private double gestureBaseStartY;
    private double gestureBaseEndY;
    private boolean gestureHistoryPushed;

    public EditorScreen(Screen parent) {
        super(Text.translatable("screen.mtr_catenary_tool.editor"));
        this.parent = parent;
    }

    private record UiButton(int x, int y, int w, int h, String label, Runnable action, boolean danger, boolean active) {
        boolean contains(double mx, double my) {
            return mx >= x && mx <= x + w && my >= y && my <= y + h;
        }
    }

    private record MenuEntry(String label, Runnable action, boolean danger) {
    }

    private record ToolbarItem(String label, Runnable action, boolean danger) {
    }

    @Override
    protected void init() {
        ClientHooks.refreshCompatibility();
        if (!viewInitialized && client != null && client.player != null) {
            centerX = (int) Math.floor(client.player.getX());
            centerZ = (int) Math.floor(client.player.getZ());
            viewInitialized = true;
            if (EditorState.getSegmentCount() > 0) {
                fitView();
            }
        }
        if (width < 320 || height < 340) {
            leftCollapsed = true;
            rightCollapsed = true;
        }
        layout();
        rebuildButtons();
        applyTopDownCamera();
        if (EditorState.getStatusMessage() == null || EditorState.getStatusMessage().isEmpty()) {
            EditorState.setStatusMessage(pendingPoint
                    ? tr("editor.mtr_catenary_tool.hint_start")
                    : tr("editor.mtr_catenary_tool.hint_idle"));
        }
    }

    private void applyTopDownCamera() {
        if (client == null || client.player == null) {
            return;
        }
        if (!cameraSaved) {
            oldPitch = client.player.getPitch();
            oldYaw = client.player.getYaw();
            cameraSaved = true;
        }
        client.player.setPitch(89.0f);
        client.player.setYaw(0.0f);
    }

    private void restoreCamera() {
        if (cameraSaved && client != null && client.player != null) {
            client.player.setPitch(oldPitch);
            client.player.setYaw(oldYaw);
        }
        cameraSaved = false;
    }

    @Override
    public void removed() {
        restoreCamera();
        super.removed();
    }

    private void layout() {
        topH = TOP_H;
        leftW = leftCollapsed ? 34 : Math.min(122, Math.max(72, width / 5));
        rightW = rightCollapsed ? 34 : Math.min(134, Math.max(78, width / 4));
        List<ToolbarItem> items = toolbarItems();
        int maxLabel = 16;
        for (ToolbarItem item : items) {
            maxLabel = Math.max(maxLabel, textRenderer.getWidth(item.label()));
        }
        int minW = Math.max(40, maxLabel + 10);
        int cols = Math.max(1, (width - 8 + GAP) / (minW + GAP));
        int rows = (items.size() + cols - 1) / cols;
        toolbarTop = Math.max(topH + 44, height - 4 - rows * (TOOLBAR_H + GAP));
        viewX = leftW;
        viewY = topH;
        viewW = Math.max(40, width - leftW - rightW);
        viewH = Math.max(40, toolbarTop - topH - 2);
    }

    private void rebuildButtons() {
        buttons.clear();
        // 折叠按钮
        if (CatenaryConfig.get().preview.mobileFloatingButtons || width >= 480) {
            buttons.add(new UiButton(2, topH + 3, 30, 30, leftCollapsed ? ">" : "<", () -> {
                leftCollapsed = !leftCollapsed;
                layout();
            }, false, false));
            buttons.add(new UiButton(width - 32, topH + 3, 30, 30, rightCollapsed ? "<" : ">", () -> {
                rightCollapsed = !rightCollapsed;
                layout();
            }, false, false));
        }
        if (CatenaryConfig.get().preview.mobileFloatingButtons && width < 640) {
            int fx = width - 40;
            int fy = Math.max(topH + 40, viewY + viewH - 4 * 36 - 6);
            final int menuButtonY = fy;
            buttons.add(new UiButton(fx, fy, 36, 32, tr("editor.mtr_catenary_tool.tb_menu"),
                    () -> openQuickMenu(fx - 4, menuButtonY), false, false));
            fy += 36;
            buttons.add(new UiButton(fx, fy, 36, 32, tr("editor.mtr_catenary_tool.tb_numeric"),
                    this::openNumericEdit, false, false));
            fy += 36;
            buttons.add(new UiButton(fx, fy, 36, 32, tr("editor.mtr_catenary_tool.undo"),
                    EditorState::undo, false, false));
            fy += 36;
            buttons.add(new UiButton(fx, fy, 36, 32, tr("editor.mtr_catenary_tool.redo"),
                    EditorState::redo, false, false));
        }

        // 顶栏预设按钮
        String[] presets = {"single_track_single_arm", "double_track_double_arm", "gantry"};
        String[] presetLabels = new String[presets.length];
        for (int i = 0; i < presets.length; i++) {
            presetLabels[i] = tr("template.mtr_catenary_tool." + presets[i]);
        }
        int pw = 42;
        int ph = 28;
        int px = width - 4 - presets.length * (pw + GAP) + GAP;
        for (int i = 0; i < presets.length; i++) {
            final String preset = presets[i];
            boolean active = preset.equals(EditorState.getStyleId());
            buttons.add(new UiButton(px + i * (pw + GAP), 3, pw, ph, presetLabels[i], () -> {
                EditorState.setStyleId(preset);
                setNoticeRaw(tr("editor.mtr_catenary_tool.notice_preset", EditorState.styleName(preset)));
            }, false, active));
        }

        // 左侧工具按钮
        if (!leftCollapsed) {
            EditorState.Tool[] tools = EditorState.Tool.values();
            int y = topH + 38;
            for (EditorState.Tool tool : tools) {
                boolean active = EditorState.getTool() == tool;
                int by = y;
                buttons.add(new UiButton(3, by, leftW - 6, 32, toolLabel(tool), () -> {
                    EditorState.setTool(tool);
                    setNoticeRaw(tr("editor.mtr_catenary_tool.notice_tool", tr(tool.translationKey())));
                }, false, active));
                y += 34;
            }
        }

        // 底部工具栏
        List<ToolbarItem> items = toolbarItems();
        int maxLabel = 16;
        for (ToolbarItem item : items) {
            maxLabel = Math.max(maxLabel, textRenderer.getWidth(item.label()));
        }
        int minW = Math.max(40, maxLabel + 10);
        int cols = Math.max(1, (width - 8 + GAP) / (minW + GAP));
        int bw = (width - 8 - GAP * (cols - 1)) / cols;
        for (int i = 0; i < items.size(); i++) {
            ToolbarItem item = items.get(i);
            int col = i % cols;
            int row = i / cols;
            int bx = 4 + col * (bw + GAP);
            int by = toolbarTop + row * (TOOLBAR_H + GAP);
            boolean active = false;
            boolean danger = item.danger();
            buttons.add(new UiButton(bx, by, bw, TOOLBAR_H, item.label(), () -> {
                item.action().run();
            }, danger, active));
        }
    }

    private String toolLabel(EditorState.Tool tool) {
        return tr(tool.translationKey());
    }

    private List<ToolbarItem> toolbarItems() {
        List<ToolbarItem> items = new ArrayList<>();
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.undo"), EditorState::undo, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.redo"), EditorState::redo, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.new_segment"), () -> {
            long id = EditorState.createTemplateSegment(cursorWorldCenterX(), defaultY(), cursorWorldCenterZ());
            if (id >= 0) {
                EditorState.selectSegment(id);
                setNoticeRaw(tr("editor.mtr_catenary_tool.notice_created"));
            }
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.append_point"), this::appendPointToSelection, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_align"), () -> {
            if (EditorState.snapSelectedYaw()) {
                setNoticeRaw(tr("editor.mtr_catenary_tool.notice_yaw_aligned"));
            }
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.delete"), this::deleteSelection, true));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.copy"), () -> {
            EditorState.copySelected();
            setNoticeRaw(tr("editor.mtr_catenary_tool.copied"));
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.paste"), () -> {
            if (EditorState.pasteClipboard(4.0, 0.0, 4.0)) {
                setNoticeRaw(tr("editor.mtr_catenary_tool.pasted"));
            }
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.mirror"), () -> {
            if (EditorState.mirrorSelected(true)) {
                setNoticeRaw(tr("editor.mtr_catenary_tool.mirrored"));
            }
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.rotate"), () -> {
            if (EditorState.rotateSelected(90.0)) {
                setNoticeRaw(tr("editor.mtr_catenary_tool.notice_rotated", "90"));
            }
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_up_y"), () -> nudgeSelectedNode(0.5), false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_down_y"), () -> nudgeSelectedNode(-0.5), false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.save"), () -> {
            boolean ok = EditorState.saveDraft();
            setNoticeRaw(tr(ok ? "editor.mtr_catenary_tool.saved" : "editor.mtr_catenary_tool.save_failed"));
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.restore"), () -> {
            boolean ok = EditorState.restoreSavedDraft();
            setNoticeRaw(tr(ok ? "editor.mtr_catenary_tool.restored" : "editor.mtr_catenary_tool.notice_no_draft"));
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.style"), () -> {
            String next = EditorState.cycleStyleId();
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_style", EditorState.styleName(next)));
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_place"), this::confirmGenerate, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_rollback"), () -> {
            ClientGeneration.sendRollback(-1L);
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_rollback_sent"));
        }, true));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_geometry"), () -> {
            EditorState.GeometryMode mode = EditorState.cycleGeometryMode();
            String name = tr(mode.translationKey());
            String applied = EditorState.getSelectedCount() > 0
                    ? tr("editor.mtr_catenary_tool.notice_geometry_applied") : "";
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_geometry_mode", name) + applied);
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_bulge_plus"), () -> adjustCurveBulge(1.0), false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_bulge_minus"), () -> adjustCurveBulge(-1.0), false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_flip"), () -> {
            int flipped = EditorState.flipSelectedCurve();
            setNoticeRaw(flipped > 0
                    ? tr("editor.mtr_catenary_tool.notice_curve_flipped", flipped)
                    : tr("editor.mtr_catenary_tool.notice_select_path_first"));
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_recompute"), () -> {
            int changed = EditorState.recomputeSelected();
            setNoticeRaw(changed > 0
                    ? tr("editor.mtr_catenary_tool.notice_recomputed_segments", changed)
                    : tr("editor.mtr_catenary_tool.notice_select_path_first"));
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_fix"), this::runAutoFix, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.snap"), () -> {
            EditorState.toggleSnapAll();
            setNoticeRaw(tr("editor.mtr_catenary_tool.left_snap", EditorState.snapSummary()));
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_vertical_curve"), () -> {
            boolean on = EditorState.toggleVerticalCurve();
            setNoticeRaw(tr(on ? "editor.mtr_catenary_tool.notice_vertical_curve_on"
                    : "editor.mtr_catenary_tool.notice_vertical_curve_off"));
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_assets"), () -> {
            EditorState.saveDraft();
            if (client != null) {
                client.setScreen(new AssetLibraryScreen(this));
            }
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.map"), () -> {
            EditorState.saveDraft();
            if (client != null) {
                client.setScreen(new MapScreen(this));
            }
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.settings"), () -> {
            if (client != null) {
                client.setScreen(new SettingsScreen(this));
            }
        }, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.clear"), this::confirmClearDraft, true));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_numeric"), this::openNumericEdit, false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_slope_plus"), () -> adjustSlope(0.5), false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.tb_slope_minus"), () -> adjustSlope(-0.5), false));
        items.add(new ToolbarItem(tr("editor.mtr_catenary_tool.close"), this::close, false));
        return items;
    }

    private void deleteSelection() {
        if (client == null) {
            return;
        }
        if (selectedNodeId >= 0 && selectedNodeSegmentId >= 0) {
            client.setScreen(new ConfirmActionScreen(this,
                    Text.translatable("editor.mtr_catenary_tool.confirm_delete_title"),
                    Text.translatable("editor.mtr_catenary_tool.confirm_delete_node"),
                    () -> {
                        EditorState.removeNode(selectedNodeSegmentId, selectedNodeId);
                        selectedNodeId = -1;
                        setNoticeRaw(tr("editor.mtr_catenary_tool.node_deleted"));
                    }));
        } else if (EditorState.getSelectedCount() > 0) {
            client.setScreen(new ConfirmActionScreen(this,
                    Text.translatable("editor.mtr_catenary_tool.confirm_delete_title"),
                    Text.translatable("editor.mtr_catenary_tool.confirm_delete_selection"),
                    () -> {
                        if (EditorState.deleteSelected()) {
                            setNoticeRaw(tr("editor.mtr_catenary_tool.segment_deleted"));
                        }
                    }));
        }
    }

    private void appendPointToSelection() {
        EditorState.appendPointToSelection(cursorWorldCenterX(), defaultY(), cursorWorldCenterZ());
        setNoticeRaw(tr("editor.mtr_catenary_tool.point_appended"));
    }

    private void nudgeSelectedNode(double delta) {
        if (selectedNodeId < 0 || selectedNodeSegmentId < 0) {
            return;
        }
        EditorState.DraftSegment segment = EditorState.getSegment(selectedNodeSegmentId);
        if (segment == null) {
            return;
        }
        for (EditorState.DraftNode node : segment.nodes) {
            if (node.id == selectedNodeId) {
                EditorState.updateNode(selectedNodeSegmentId, selectedNodeId, node.x, node.y + delta, node.z, node.yaw, node.pitch);
                break;
            }
        }
    }

    private void adjustCurveBulge(double delta) {
        int changed = EditorState.adjustBulge(EditorState.getSelectedCount() > 0, delta);
        if (changed > 0) {
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_bulge_changed", changed,
                    String.format(Locale.ROOT, "%+.1f", delta)));
        } else {
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_bulge_default",
                    String.format(Locale.ROOT, "%.1f", EditorState.getGeometryBulge())));
        }
    }

    private void runAutoFix() {
        EditorState.FixResult result = EditorState.applyAutoFixes(EditorState.getSelectedCount() > 0);
        if (result.fixed == 0) {
            setNoticeRaw(result.remainingIssues > 0
                    ? tr("editor.mtr_catenary_tool.notice_fix_none_remaining", result.remainingIssues)
                    : tr("editor.mtr_catenary_tool.notice_fix_none"));
            return;
        }
        String detail = result.notes.isEmpty() ? "" : " (" + result.notes.get(0)
                + (result.notes.size() > 1 ? tr("editor.mtr_catenary_tool.notice_fix_more") : "") + ")";
        String remaining = result.remainingIssues > 0
                ? tr("editor.mtr_catenary_tool.notice_fix_remaining", result.remainingIssues) : "";
        setNoticeRaw(tr("editor.mtr_catenary_tool.notice_fix_done", result.fixed, detail, remaining));
    }

    private void adjustSlope(double delta) {
        int changed = EditorState.adjustSelectedSlope(delta);
        if (changed > 0) {
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_slope_changed", changed,
                    String.format(Locale.ROOT, "%+.1f", delta)));
        } else {
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_slope_select"));
        }
    }

    private void openNumericEdit() {
        if (client == null) {
            return;
        }
        if (selectedNodeSegmentId >= 0 && selectedNodeId >= 0) {
            EditorState.DraftSegment segment = EditorState.getSegment(selectedNodeSegmentId);
            EditorState.DraftNode node = null;
            if (segment != null) {
                for (EditorState.DraftNode candidate : segment.nodes) {
                    if (candidate.id == selectedNodeId) {
                        node = candidate;
                        break;
                    }
                }
            }
            if (node == null) {
                setNoticeRaw(tr("editor.mtr_catenary_tool.notice_numeric_select"));
                return;
            }
            final long segId = selectedNodeSegmentId;
            final long nodeId = selectedNodeId;
            List<NumericEditScreen.Field> fields = List.of(
                    new NumericEditScreen.Field("numeric.x", node.x, -30000000, 30000000, 0.5),
                    new NumericEditScreen.Field("numeric.y", node.y, -64, 320, 0.5),
                    new NumericEditScreen.Field("numeric.z", node.z, -30000000, 30000000, 0.5),
                    new NumericEditScreen.Field("numeric.yaw", node.yaw, -180, 180, 1.0),
                    new NumericEditScreen.Field("numeric.pitch", node.pitch, -90, 90, 1.0));
            client.setScreen(new NumericEditScreen(this,
                    Text.translatable("editor.mtr_catenary_tool.numeric_node_title"), fields, values -> {
                        EditorState.updateNode(segId, nodeId, values[0], values[1], values[2], values[3], values[4]);
                        EditorState.setStatusMessage(tr("editor.mtr_catenary_tool.notice_numeric_applied"));
                    }));
            return;
        }
        if (EditorState.getSelectedCount() >= 1) {
            EditorState.DraftSegment segment = EditorState.getSelectedSegments().get(0);
            if (segment == null || segment.nodes.size() < 2) {
                setNoticeRaw(tr("editor.mtr_catenary_tool.notice_numeric_select"));
                return;
            }
            EditorState.DraftNode first = segment.nodes.get(0);
            EditorState.DraftNode last = segment.nodes.get(segment.nodes.size() - 1);
            final long segId = segment.id;
            List<NumericEditScreen.Field> fields = List.of(
                    new NumericEditScreen.Field("numeric.start_x", first.x, -30000000, 30000000, 0.5),
                    new NumericEditScreen.Field("numeric.start_y", first.y, -64, 320, 0.5),
                    new NumericEditScreen.Field("numeric.start_z", first.z, -30000000, 30000000, 0.5),
                    new NumericEditScreen.Field("numeric.end_x", last.x, -30000000, 30000000, 0.5),
                    new NumericEditScreen.Field("numeric.end_y", last.y, -64, 320, 0.5),
                    new NumericEditScreen.Field("numeric.end_z", last.z, -30000000, 30000000, 0.5),
                    new NumericEditScreen.Field("numeric.bulge", segment.curveBulge, -64, 64, 0.5));
            client.setScreen(new NumericEditScreen(this,
                    Text.translatable("editor.mtr_catenary_tool.numeric_segment_title"), fields, values -> {
                        EditorState.applySegmentEndpoints(segId, values[0], values[1], values[2],
                                values[3], values[4], values[5], values[6]);
                        EditorState.setStatusMessage(tr("editor.mtr_catenary_tool.notice_numeric_applied"));
                    }));
            return;
        }
        setNoticeRaw(tr("editor.mtr_catenary_tool.notice_numeric_select"));
    }

    private void beginGesture(double mx, double my) {
        long segId = -1L;
        if (EditorState.getSelectedCount() == 1) {
            segId = EditorState.getSelectedSegments().get(0).id;
        }
        if (segId < 0L) {
            Long near = nearestSegment(mx, my, 20.0);
            if (near != null) {
                segId = near;
            }
        }
        if (segId < 0L) {
            EditorState.Support support = EditorState.nearestSupport(screenToWorldX(mx), screenToWorldZ(my),
                    Math.max(2.0, 16.0 / scale));
            if (support != null) {
                segId = support.segmentId;
            }
        }
        nodeDragging = false;
        dragMoved = false;
        dragSupportSegmentId = -1;
        dragSupportIndex = -1;
        boxSelecting = false;
        panning = false;
        pendingPoint = false;
        menuOpen = false;
        if (segId < 0L) {
            gestureActive = false;
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_gesture_no_path"));
            return;
        }
        EditorState.DraftSegment segment = EditorState.getSegment(segId);
        if (segment == null || segment.nodes.size() < 2) {
            gestureActive = false;
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_gesture_no_path"));
            return;
        }
        gestureActive = true;
        gestureHistoryPushed = false;
        gestureSegmentId = segId;
        gestureStartX = mx;
        gestureStartY = my;
        gestureBaseBulge = segment.curveBulge;
        gestureBaseStartY = segment.nodes.get(0).y;
        gestureBaseEndY = segment.nodes.get(segment.nodes.size() - 1).y;
        EditorState.selectSegment(segId);
        selectedNodeId = -1;
        selectedNodeSegmentId = -1;
        setNoticeRaw(tr("editor.mtr_catenary_tool.notice_gesture_adjust", "0.00", "0.00"));
    }

    private void updateGesture(double mx, double my) {
        if (!gestureActive) {
            return;
        }
        double dx = mx - gestureStartX;
        double dy = my - gestureStartY;
        double bulge = gestureBaseBulge + dx / Math.max(0.5, scale) * 0.2;
        double endY = gestureBaseEndY - dy / Math.max(0.5, scale);
        if (!gestureHistoryPushed && (Math.abs(dx) > 1.0 || Math.abs(dy) > 1.0)) {
            EditorState.pushHistory();
            gestureHistoryPushed = true;
        }
        if (gestureHistoryPushed) {
            EditorState.applyGestureGeometrySilent(gestureSegmentId, bulge, gestureBaseStartY, endY);
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_gesture_adjust",
                    String.format(Locale.ROOT, "%+.2f", bulge - gestureBaseBulge),
                    String.format(Locale.ROOT, "%+.2f", endY - gestureBaseEndY)));
        }
    }

    private void finishGesture() {
        gestureActive = false;
        gestureHistoryPushed = false;
        gestureSegmentId = -1L;
    }

    private void updateLongPress() {
        if (!leftButtonDown || gestureActive || longPressFired || menuOpen || leftPressStart <= 0L) {
            return;
        }
        if (client == null || client.currentScreen != this) {
            return;
        }
        if (leftMoved || System.currentTimeMillis() - leftPressStart < 500L) {
            return;
        }
        if (!isInsideView(mouseX, mouseY)) {
            return;
        }
        longPressFired = true;
        pendingPoint = false;
        nodeDragging = false;
        dragMoved = false;
        dragSupportSegmentId = -1;
        dragSupportIndex = -1;
        boxSelecting = false;
        panning = false;
        Long segId = nearestSegment(mouseX, mouseY, 18.0);
        if (segId == null) {
            EditorState.Support support = EditorState.nearestSupport(screenToWorldX(mouseX), screenToWorldZ(mouseY),
                    Math.max(2.0, 14.0 / scale));
            if (support != null) {
                segId = support.segmentId;
            }
        }
        if (segId != null) {
            openContextMenu(segId, (int) mouseX, (int) mouseY);
        } else {
            openQuickMenu((int) mouseX, (int) mouseY);
        }
    }

    private void openQuickMenu(int mx, int my) {
        menuEntries.clear();
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_numeric"), this::openNumericEdit, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.undo"), EditorState::undo, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.redo"), EditorState::redo, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.save"), () -> {
            boolean ok = EditorState.saveDraft();
            setNoticeRaw(tr(ok ? "editor.mtr_catenary_tool.saved" : "editor.mtr_catenary_tool.save_failed"));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.tb_assets"), () -> {
            EditorState.saveDraft();
            if (client != null) {
                client.setScreen(new AssetLibraryScreen(this));
            }
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.snap"), () -> {
            EditorState.toggleSnapAll();
            setNoticeRaw(tr("editor.mtr_catenary_tool.left_snap", EditorState.snapSummary()));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_cancel"), () -> {
        }, false));
        menuX = Math.max(2, Math.min(width - menuW - 2, mx));
        menuItemH = Math.max(18, Math.min(30, (height - 8) / Math.max(1, menuEntries.size())));
        int totalH = menuEntries.size() * menuItemH + 6;
        menuY = Math.max(2, Math.min(height - totalH - 2, my));
        menuOpen = true;
    }

    private void confirmClearDraft() {
        long now = System.currentTimeMillis();
        if (clearConfirmPending && now < clearConfirmUntil) {
            EditorState.discardDraft();
            clearConfirmPending = false;
            setNoticeRaw(tr("editor.mtr_catenary_tool.cleared"));
            return;
        }
        clearConfirmPending = true;
        clearConfirmUntil = now + 3000L;
        setNoticeRaw(tr("editor.mtr_catenary_tool.clear_confirm_hint"));
    }

    private void confirmGenerate() {
        if (!ClientHooks.compatibility().ok()) {
            setNoticeRaw(ClientHooks.compatibility().summary());
            return;
        }
        if (!EditorState.isCurrentStyleCalibrated()) {
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_style_uncalibrated"));
            return;
        }
        EditorState.Validation validation = EditorState.validateForGeneration();
        if (!validation.valid) {
            if (!validation.issues.isEmpty()) {
                setNoticeRaw(validation.issues.get(0).getString());
            }
            return;
        }
        EditorState.saveDraft();
        if (client != null) {
            client.setScreen(new GenerationConfirmScreen(this));
        }
    }

    private void setNoticeRaw(String message) {
        EditorState.setStatusMessage(message);
    }

    private static String tr(String key, Object... args) {
        return Text.translatable(key, args).getString();
    }

    private int cursorWorldCenterX() {
        return (int) Math.floor(screenToWorldX(mouseX));
    }

    private int cursorWorldCenterZ() {
        return (int) Math.floor(screenToWorldZ(mouseY));
    }

    private int defaultY() {
        if (client != null && client.player != null) {
            return (int) Math.floor(client.player.getY());
        }
        return 64;
    }

    private double screenToWorldX(double sx) {
        return centerX + (sx - (viewX + viewW / 2.0)) / scale;
    }

    private double screenToWorldZ(double sy) {
        return centerZ + (sy - (viewY + viewH / 2.0)) / scale;
    }

    private double worldToScreenX(double wx) {
        return viewX + viewW / 2.0 + (wx - centerX) * scale;
    }

    private double worldToScreenZ(double wz) {
        return viewY + viewH / 2.0 + (wz - centerZ) * scale;
    }

    private void fitView() {
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        boolean any = false;
        for (EditorState.DraftSegment segment : EditorState.getSegments()) {
            for (EditorState.DraftNode node : segment.nodes) {
                any = true;
                minX = Math.min(minX, node.x);
                maxX = Math.max(maxX, node.x);
                minZ = Math.min(minZ, node.z);
                maxZ = Math.max(maxZ, node.z);
            }
        }
        if (!any) {
            return;
        }
        centerX = (int) Math.floor((minX + maxX) / 2.0);
        centerZ = (int) Math.floor((minZ + maxZ) / 2.0);
        double spanX = Math.max(1.0, maxX - minX + 24.0);
        double spanZ = Math.max(1.0, maxZ - minZ + 24.0);
        scale = Math.max(0.25, Math.min(16.0, Math.min(viewW / spanX, viewH / spanZ)));
    }

    @Override
    public void renderBackground(DrawContext context) {
        context.fill(0, 0, width, height, 0x8C0D1218);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        this.mouseX = mouseX;
        this.mouseY = mouseY;
        applyTopDownCamera();
        rebuildButtons();
        updateHoverBlock();
        updateLongPress();
        renderBackground(context);
        drawMap(context);
        drawStatusBar(context);
        drawSidePanels(context);
        drawNotice(context);
        drawButtons(context);
        drawContextMenu(context);
        super.render(context, mouseX, mouseY, delta);
    }

    private void updateHoverBlock() {
        hoverValid = false;
        hoverBlockName = "";
        if (!isInsideView(mouseX, mouseY) || client == null || client.world == null) {
            return;
        }
        int bx = (int) Math.floor(screenToWorldX(mouseX));
        int bz = (int) Math.floor(screenToWorldZ(mouseY));
        int top = client.world.getTopY(Heightmap.Type.MOTION_BLOCKING, bx, bz);
        int by = Math.max(client.world.getBottomY(), top - 1);
        BlockPos pos = new BlockPos(bx, by, bz);
        BlockState state = client.world.getBlockState(pos);
        if (state.isAir()) {
            return;
        }
        hoverValid = true;
        hoverBlockX = bx;
        hoverBlockY = top;
        hoverBlockZ = bz;
        hoverBlockName = state.getBlock().getName().getString();
    }

    private boolean isInsideView(double mx, double my) {
        return mx >= viewX && mx <= viewX + viewW && my >= viewY && my <= viewY + viewH;
    }

    private void drawStatusBar(DrawContext context) {
        int fullW = width;
        context.fill(0, 0, fullW, topH, MtrTechTheme.PANEL_BG);
        context.fill(0, topH - 1, fullW, topH, MtrTechTheme.BORDER);
        int presetArea = 3 * 44 + 4;
        int textW = Math.max(60, fullW - presetArea - 8);

        String styleName = EditorState.styleName(EditorState.getStyleId());
        String toolName = tr(EditorState.getTool().translationKey());
        drawTrimmed(context, tr("editor.mtr_catenary_tool.status_bar", toolName, styleName),
                4, 3, textW, MtrTechTheme.ACCENT);

        EditorState.Metrics metrics = EditorState.draftMetrics();
        String metricLine = tr("editor.mtr_catenary_tool.status_bar_metrics",
                String.format(Locale.ROOT, "%.1f", metrics.length),
                metrics.radiusLabel(), metrics.slopeLabel(),
                EditorState.getSegmentCount(), EditorState.getNodeCount());
        drawTrimmed(context, metricLine, 4, 15, textW, MtrTechTheme.TEXT_SECONDARY);

        String status = EditorState.getStatusMessage();
        int statusColor = MtrTechTheme.TEXT_PRIMARY;
        CatenaryConfig config = CatenaryConfig.get();
        int warningColor = MtrTechTheme.parseHex(config.preview.warningColor, MtrTechTheme.WARNING);
        int errorColor = MtrTechTheme.parseHex(config.preview.errorColor, MtrTechTheme.ERROR);
        if (!ClientHooks.compatibility().ok()) {
            status = ClientHooks.compatibility().summary();
            statusColor = errorColor;
        } else if (!EditorState.isCurrentStyleCalibrated()) {
            status = tr("editor.mtr_catenary_tool.notice_style_uncalibrated");
            statusColor = warningColor;
        } else {
            EditorState.Validation validation = EditorState.validate(EditorState.getSelectedCount() > 0);
            if (!validation.valid && !validation.issues.isEmpty()) {
                status = config.preview.showValidationReason
                        ? validation.issues.get(0).getString()
                        : tr("editor.mtr_catenary_tool.seg_bad");
                statusColor = warningColor;
            }
        }
        drawTrimmed(context, status, 4, 27, textW, statusColor);

        // MTR / MSD 状态指示灯
        ClientHooks.compatibility();
        boolean mtrOk = ClientHooks.compatibility().mtrPresent() && ClientHooks.compatibility().mtrVersionOk();
        boolean msdOk = ClientHooks.compatibility().msdPresent() && ClientHooks.compatibility().msdVersionOk();
        context.fill(width - 150, 8, width - 144, 14, mtrOk ? MtrTechTheme.SUCCESS : MtrTechTheme.ERROR);
        context.drawTextWithShadow(textRenderer, "M", width - 162, 7, MtrTechTheme.TEXT_SECONDARY);
        context.fill(width - 150, 22, width - 144, 28, msdOk ? MtrTechTheme.SUCCESS : MtrTechTheme.ERROR);
        context.drawTextWithShadow(textRenderer, "S", width - 162, 21, MtrTechTheme.TEXT_SECONDARY);
    }

    private void drawSidePanels(DrawContext context) {
        MtrTechTheme.drawPanel(context, 0, topH, leftW, viewH, false);
        MtrTechTheme.drawPanel(context, width - rightW, topH, rightW, viewH, false);
        if (!leftCollapsed) {
            context.drawTextWithShadow(textRenderer, tr("hud.mtr_catenary_tool.tools"),
                    6, topH + 23, MtrTechTheme.TEXT_SECONDARY);
            int y = topH + 38 + EditorState.Tool.values().length * 34 + 2;
            if (y + 34 < topH + viewH) {
                context.drawTextWithShadow(textRenderer, tr("editor.mtr_catenary_tool.style"),
                        6, y, MtrTechTheme.TEXT_SECONDARY);
                y += 12;
                drawTrimmed(context, EditorState.styleName(EditorState.getStyleId()), 6, y, leftW - 10, MtrTechTheme.ACCENT);
                y += 12;
                String geometryName = tr(EditorState.getGeometryMode().translationKey());
                drawTrimmed(context, tr("editor.mtr_catenary_tool.left_geometry", geometryName,
                        String.format(Locale.ROOT, "%.1f", EditorState.getGeometryBulge())),
                        6, y, leftW - 10, MtrTechTheme.TEXT_SECONDARY);
                y += 12;
                drawTrimmed(context, tr("editor.mtr_catenary_tool.left_snap", EditorState.snapSummary()),
                        6, y, leftW - 10, MtrTechTheme.TEXT_SECONDARY);
                y += 12;
                drawTrimmed(context, tr("editor.mtr_catenary_tool.left_angle_selected",
                        EditorState.snapAngleLabel(), EditorState.getSelectedCount()),
                        6, y, leftW - 10, MtrTechTheme.TEXT_SECONDARY);
            }
        }
        int rx = width - rightW + 5;
        if (rightCollapsed) {
            return;
        }
        int y = topH + 39;
        context.drawTextWithShadow(textRenderer, tr("editor.mtr_catenary_tool.panel_title"),
                rx, topH + 23, MtrTechTheme.TEXT_SECONDARY);
        EditorState.DraftSegment seg = selectedNodeSegmentId >= 0
                ? EditorState.getSegment(selectedNodeSegmentId)
                : (EditorState.getSelectedCount() == 1 ? EditorState.getSelectedSegments().get(0) : null);
        if (seg == null) {
            context.drawTextWithShadow(textRenderer, tr("editor.mtr_catenary_tool.panel_no_selection"),
                    rx, y, MtrTechTheme.TEXT_SECONDARY);
            y += 13;
            context.drawTextWithShadow(textRenderer, tr("editor.mtr_catenary_tool.panel_hint_two_point"),
                    rx, y, MtrTechTheme.TEXT_SECONDARY);
            y += 13;
            context.drawTextWithShadow(textRenderer, tr("editor.mtr_catenary_tool.panel_hint_context_menu"),
                    rx, y, MtrTechTheme.TEXT_SECONDARY);
            return;
        }
        CatenaryConfig previewConfig = CatenaryConfig.get();
        int highlightColor = MtrTechTheme.parseHex(previewConfig.preview.highlightColor, MtrTechTheme.ACCENT);
        int warningColor = MtrTechTheme.parseHex(previewConfig.preview.warningColor, MtrTechTheme.WARNING);
        int errorColor = MtrTechTheme.parseHex(previewConfig.preview.errorColor, MtrTechTheme.ERROR);
        int successColor = previewConfig.preview.conflictHighlight ? MtrTechTheme.SUCCESS : highlightColor;
        int maxTextW = rightW - 10;
        drawTrimmed(context, seg.name, rx, y, maxTextW, MtrTechTheme.TEXT_PRIMARY);
        y += 13;
        drawTrimmed(context, tr("editor.mtr_catenary_tool.left_style", EditorState.styleName(seg.styleId)),
                rx, y, maxTextW, highlightColor);
        y += 13;
        String group = seg.group == null || seg.group.isEmpty()
                ? tr("editor.mtr_catenary_tool.group_default_short")
                : EditorState.groupDisplayName(seg.group);
        drawTrimmed(context, tr("editor.mtr_catenary_tool.panel_group", group),
                rx, y, maxTextW, MtrTechTheme.TEXT_SECONDARY);
        y += 13;
        drawTrimmed(context, tr("editor.mtr_catenary_tool.panel_forced_form",
                EditorState.forcedFormDisplay(seg.forcedForm)),
                rx, y, maxTextW, MtrTechTheme.TEXT_SECONDARY);
        y += 13;
        drawTrimmed(context, tr("editor.mtr_catenary_tool.panel_color",
                String.format(Locale.ROOT, "%08X", EditorState.colorOf(seg))),
                rx, y, maxTextW, MtrTechTheme.TEXT_SECONDARY);
        y += 15;
        context.drawTextWithShadow(textRenderer,
                tr("hud.mtr_catenary_tool.field.node", seg.nodes.size()),
                rx, y, MtrTechTheme.TEXT_SECONDARY);
        y += 13;
        int connectorCount = EditorState.listConnectors(seg).size();
        drawTrimmed(context, tr("editor.mtr_catenary_tool.panel_connectors", connectorCount,
                tr(seg.connectorsCustomized ? "editor.mtr_catenary_tool.connectors_custom"
                        : "editor.mtr_catenary_tool.connectors_auto")),
                rx, y, maxTextW, MtrTechTheme.TEXT_SECONDARY);
        y += 13;
        EditorState.Metrics m = EditorState.metricsOf(List.of(seg));
        drawTrimmed(context, tr("editor.mtr_catenary_tool.panel_length_radius",
                String.format(Locale.ROOT, "%.1f", m.length), m.radiusLabel()),
                rx, y, maxTextW, MtrTechTheme.TEXT_SECONDARY);
        y += 13;
        drawTrimmed(context, tr("editor.mtr_catenary_tool.panel_slope_angle",
                m.slopeLabel(), String.format(Locale.ROOT, "%.1f", m.maxTurnDegrees)),
                rx, y, maxTextW, MtrTechTheme.TEXT_SECONDARY);
        y += 15;
        if (selectedNodeId >= 0) {
            for (EditorState.DraftNode node : seg.nodes) {
                if (node.id == selectedNodeId) {
                    context.drawTextWithShadow(textRenderer, tr("editor.mtr_catenary_tool.panel_selected_node"),
                            rx, y, warningColor);
                    y += 13;
                    drawTrimmed(context, String.format(Locale.ROOT, "X %.2f Y %.2f", node.x, node.y), rx, y, maxTextW, MtrTechTheme.TEXT_PRIMARY);
                    y += 12;
                    drawTrimmed(context, String.format(Locale.ROOT, "Z %.2f Yaw %.1f", node.z, node.yaw), rx, y, maxTextW, MtrTechTheme.TEXT_PRIMARY);
                    break;
                }
            }
            y += 15;
        }
        boolean valid = EditorState.isSegmentValid(seg);
        context.drawTextWithShadow(textRenderer,
                tr(valid ? "editor.mtr_catenary_tool.panel_status_ok" : "editor.mtr_catenary_tool.panel_status_bad"),
                rx, y, valid ? successColor : errorColor);
        y += 14;
        if (previewConfig.preview.showValidationReason) {
            EditorState.Validation validation = EditorState.validate(EditorState.getSelectedCount() > 0);
            if (!validation.issues.isEmpty()) {
                context.drawTextWithShadow(textRenderer, tr("editor.mtr_catenary_tool.panel_validation"),
                        rx, y, warningColor);
                y += 12;
                int shown = 0;
                for (Text issue : validation.issues) {
                    if (y > topH + viewH - 12 || shown >= 4) {
                        break;
                    }
                    drawTrimmed(context, issue.getString(), rx, y, maxTextW, warningColor);
                    y += 11;
                    shown++;
                }
            }
        }
    }

    private void drawMap(DrawContext context) {
        CatenaryConfig.Preview preview = CatenaryConfig.get().preview;
        int roadbedColor = MtrTechTheme.parseHex(preview.roadbedColor, MtrTechTheme.ACCENT);
        int highlightColor = MtrTechTheme.parseHex(preview.highlightColor, MtrTechTheme.ACCENT);
        int errorSegmentColor = MtrTechTheme.parseHex(preview.errorSegmentColor, MtrTechTheme.ERROR);
        int warningColor = MtrTechTheme.parseHex(preview.warningColor, MtrTechTheme.WARNING);
        int baseThickness = Math.max(1, (int) Math.round(preview.lineWidth));
        context.fill(viewX, viewY, viewX + viewW, viewY + viewH, 0x660A0F15);
        context.enableScissor(viewX, viewY, viewX + viewW, viewY + viewH);
        drawGrid(context);

        long hoveredSegId = isInsideView(mouseX, mouseY) ? nearestSegment(mouseX, mouseY, 10.0) : null;
        for (EditorState.DraftSegment segment : EditorState.getSegments()) {
            if (segment.nodes.isEmpty()) {
                continue;
            }
            boolean validSeg = EditorState.isSegmentValid(segment);
            boolean selected = EditorState.isSelected(segment.id);
            int color = preview.conflictHighlight && !validSeg ? errorSegmentColor
                    : selected ? highlightColor : roadbedColor;
            int thickness = (selected || (hoveredSegId == segment.id)) ? baseThickness + 1 : baseThickness;
            for (int i = 1; i < segment.nodes.size(); i++) {
                EditorState.DraftNode a = segment.nodes.get(i - 1);
                EditorState.DraftNode b = segment.nodes.get(i);
                drawMapLine(context,
                        (int) Math.round(worldToScreenX(a.x)), (int) Math.round(worldToScreenZ(a.z)),
                        (int) Math.round(worldToScreenX(b.x)), (int) Math.round(worldToScreenZ(b.z)),
                        color, thickness);
            }
            for (EditorState.DraftNode node : segment.nodes) {
                int nx = (int) Math.round(worldToScreenX(node.x));
                int nz = (int) Math.round(worldToScreenZ(node.z));
                int nodeColor = selected && node.id == selectedNodeId ? warningColor
                        : (selected ? highlightColor : color);
                context.fill(nx - 2, nz - 2, nx + 3, nz + 3, nodeColor);
            }
        }

        drawSampling(context);
        drawConnectors(context);
        drawWires(context);
        drawSupports(context);
        drawHoverBlock(context);
        drawPendingLine(context);
        drawGhostPreview(context);
        drawBoxSelection(context);
        drawViewBadge(context);
        context.disableScissor();
    }

    private void drawSampling(DrawContext context) {
        CatenaryConfig config = CatenaryConfig.get();
        CatenaryConfig.Sampling sampling = config.sampling;
        if (!sampling.showCenterLine) {
            return;
        }
        int tangentColor = MtrTechTheme.withOpacity(
                MtrTechTheme.parseHex(config.preview.catenaryColor, MtrTechTheme.SUCCESS), 0.75);
        int normalColor = MtrTechTheme.withOpacity(
                MtrTechTheme.parseHex(config.preview.messengerColor, MtrTechTheme.WARNING), 0.75);
        for (EditorState.DraftSegment segment : EditorState.getSegments()) {
            if (segment.nodes.size() < 2) {
                continue;
            }
            List<EditorState.Sample> samples = EditorState.sampleSegment(segment);
            if (samples.isEmpty()) {
                continue;
            }
            int prevX = Integer.MIN_VALUE;
            int prevZ = Integer.MIN_VALUE;
            for (EditorState.Sample sample : samples) {
                int sx = (int) Math.round(worldToScreenX(sample.x));
                int sz = (int) Math.round(worldToScreenZ(sample.z));
                if (prevX != Integer.MIN_VALUE) {
                    if (sampling.showTangent && (Math.abs(sx - prevX) > 5 || Math.abs(sz - prevZ) > 5)) {
                        int tx = (int) Math.round(sx + sample.tangentX * 5);
                        int tz = (int) Math.round(sz + sample.tangentZ * 5);
                        drawMapLine(context, sx, sz, tx, tz, tangentColor, 1);
                    }
                    if (sampling.showNormal && (Math.abs(sx - prevX) > 5 || Math.abs(sz - prevZ) > 5)) {
                        int nx = (int) Math.round(sx + sample.normalX * 5);
                        int nz = (int) Math.round(sz + sample.normalZ * 5);
                        drawMapLine(context, sx, sz, nx, nz, normalColor, 1);
                    }
                }
                prevX = sx;
                prevZ = sz;
                if (sampling.showCurvatureLabels && sample.keyPoint) {
                    String label = sample.radiusLabel();
                    context.drawTextWithShadow(textRenderer, label, sx + 4, sz - 10, MtrTechTheme.TEXT_SECONDARY);
                }
            }
        }
        // 实时读数：鼠标附近采样点
        EditorState.Sample nearest = EditorState.nearestSample(screenToWorldX(mouseX), screenToWorldZ(mouseY),
                Math.max(3.0, 12.0 / scale));
        if (nearest != null) {
            int sx = (int) Math.round(worldToScreenX(nearest.x));
            int sz = (int) Math.round(worldToScreenZ(nearest.z));
            context.fill(sx - 2, sz - 2, sx + 3, sz + 3, MtrTechTheme.WARNING);
            String readout = tr("editor.mtr_catenary_tool.readout_sample", nearest.tangentLabel(),
                    nearest.normalLabel(), nearest.radiusLabel(), nearest.slopeLabel());
            int maxW = Math.max(40, viewW - 8);
            String shown = textRenderer.trimToWidth(readout, maxW - 8);
            int tw = textRenderer.getWidth(shown) + 8;
            int bx = viewX + 4;
            int by = viewY + viewH - 32;
            MtrTechTheme.drawRoundedFill(context, bx, by, tw, 14, 3, 0xCC0D1218);
            context.drawTextWithShadow(textRenderer, shown, bx + 4, by + 3, MtrTechTheme.ACCENT);
        }
    }

    private void drawConnectors(DrawContext context) {
        CatenaryConfig config = CatenaryConfig.get();
        if (!config.preview.showConnectionHint) {
            return;
        }
        int connectorColor = MtrTechTheme.parseHex(config.preview.warningColor, MtrTechTheme.WARNING);
        for (EditorState.DraftSegment segment : EditorState.getSegments()) {
            List<EditorState.DraftConnector> connectors = EditorState.listConnectors(segment);
            for (int i = 0; i < connectors.size(); i++) {
                EditorState.DraftConnector connector = connectors.get(i);
                int sx = (int) Math.round(worldToScreenX(connector.x));
                int sz = (int) Math.round(worldToScreenZ(connector.z));
                context.fill(sx - 2, sz - 2, sx + 3, sz + 3, 0xCC0D1218);
                context.drawBorder(sx - 2, sz - 2, 5, 5, connectorColor);
                context.drawTextWithShadow(textRenderer, String.valueOf(i + 1), sx + 4, sz - 4,
                        MtrTechTheme.TEXT_SECONDARY);
            }
        }
    }

    private void drawWires(DrawContext context) {
        CatenaryConfig config = CatenaryConfig.get();
        if (!config.preview.showConnectionHint) {
            return;
        }
        CatenaryConfig.Profile profile = config.profile;
        int contactColor = MtrTechTheme.parseHex(config.preview.catenaryColor, MtrTechTheme.SUCCESS);
        int messengerColor = MtrTechTheme.parseHex(config.preview.messengerColor, MtrTechTheme.WARNING);
        int ropeColor = MtrTechTheme.withOpacity(messengerColor, 0.8);
        int thickness = Math.max(1, (int) Math.round(config.preview.lineWidth));
        for (EditorState.DraftSegment segment : EditorState.getSegments()) {
            List<EditorState.Support> supports = EditorState.layoutSupports(segment);
            if (supports.isEmpty()) {
                continue;
            }
            double messengerOffset = 1.2;
            for (int i = 1; i < supports.size(); i++) {
                EditorState.Support a = supports.get(i - 1);
                EditorState.Support b = supports.get(i);
                if (a.avoided || b.avoided) {
                    continue;
                }
                drawMapLine(context,
                        (int) Math.round(worldToScreenX(a.anchorX)), (int) Math.round(worldToScreenZ(a.anchorZ)),
                        (int) Math.round(worldToScreenX(b.anchorX)), (int) Math.round(worldToScreenZ(b.anchorZ)),
                        contactColor, thickness);
                double ay = worldToScreenZ(a.anchorZ) - messengerOffset * scale;
                double by = worldToScreenZ(b.anchorZ) - messengerOffset * scale;
                drawMapLine(context,
                        (int) Math.round(worldToScreenX(a.anchorX)), (int) Math.round(ay),
                        (int) Math.round(worldToScreenX(b.anchorX)), (int) Math.round(by),
                        MtrTechTheme.withOpacity(messengerColor, 0.7), thickness);
                int droppers = Math.max(0, (int) Math.floor(Math.abs(b.s - a.s) / Math.max(0.5, profile.dropperSpacing)) - 1);
                for (int d = 1; d <= droppers; d++) {
                    double t = d / (double) (droppers + 1);
                    int dx = (int) Math.round(worldToScreenX(a.anchorX + (b.anchorX - a.anchorX) * t));
                    int cz = (int) Math.round(worldToScreenZ(a.anchorZ + (b.anchorZ - a.anchorZ) * t));
                    int mz = (int) Math.round(cz - messengerOffset * scale);
                    drawMapLine(context, dx, cz, dx, mz, MtrTechTheme.withOpacity(contactColor, 0.5), 1);
                }
            }
            if (profile.anchorRopeLength > 1e-3) {
                drawAnchorRope(context, supports.get(0), supports.get(Math.min(1, supports.size() - 1)),
                        profile.anchorRopeLength, ropeColor, thickness);
                drawAnchorRope(context, supports.get(supports.size() - 1),
                        supports.get(Math.max(0, supports.size() - 2)),
                        profile.anchorRopeLength, ropeColor, thickness);
            }
        }
    }

    private void drawAnchorRope(DrawContext context, EditorState.Support end, EditorState.Support next,
                                double ropeLength, int color, int thickness) {
        double dx = end.anchorX - next.anchorX;
        double dz = end.anchorZ - next.anchorZ;
        double len = Math.hypot(dx, dz);
        if (len < 1e-6) {
            return;
        }
        double ex = end.anchorX + dx / len * ropeLength;
        double ez = end.anchorZ + dz / len * ropeLength;
        drawMapLine(context,
                (int) Math.round(worldToScreenX(end.anchorX)), (int) Math.round(worldToScreenZ(end.anchorZ)),
                (int) Math.round(worldToScreenX(ex)), (int) Math.round(worldToScreenZ(ez)),
                color, thickness);
    }

    private void drawSupports(DrawContext context) {
        CatenaryConfig previewConfig = CatenaryConfig.get();
        int successColor = MtrTechTheme.parseHex(previewConfig.preview.catenaryColor, MtrTechTheme.SUCCESS);
        int warningColor = MtrTechTheme.parseHex(previewConfig.preview.warningColor, MtrTechTheme.WARNING);
        int errorColor = MtrTechTheme.parseHex(previewConfig.preview.errorColor, MtrTechTheme.ERROR);
        int highlightColor = MtrTechTheme.parseHex(previewConfig.preview.highlightColor, MtrTechTheme.ACCENT);
        hoverSupport = isInsideView(mouseX, mouseY)
                ? EditorState.nearestSupport(screenToWorldX(mouseX), screenToWorldZ(mouseY), Math.max(2.0, 12.0 / scale))
                : null;
        for (EditorState.Support support : EditorState.layoutAllSupports()) {
            int px = (int) Math.round(worldToScreenX(support.poleX));
            int pz = (int) Math.round(worldToScreenZ(support.poleZ));
            int ax = (int) Math.round(worldToScreenX(support.anchorX));
            int az = (int) Math.round(worldToScreenZ(support.anchorZ));
            boolean hover = hoverSupport != null && hoverSupport.segmentId == support.segmentId
                    && hoverSupport.index == support.index;
            boolean dragging = dragSupportSegmentId == support.segmentId && dragSupportIndex == support.index;
            int color = support.avoided ? errorColor : (support.locked ? warningColor : successColor);
            if (hover || dragging) {
                color = highlightColor;
            }
            if ((support.locked || !support.poleRequired) && support.poleRequired) {
                drawMapLine(context, px, pz, ax, az, warningColor, Math.max(1, (int) Math.round(previewConfig.preview.lineWidth)));
            }
            if (support.poleRequired && !support.avoided) {
                context.fill(px - 3, pz - 3, px + 4, pz + 4, 0xCC0D1218);
                context.drawBorder(px - 3, pz - 3, 7, 7, color);
                context.fill(px - 1, pz - 1, px + 2, pz + 2, color);
            }
            if (previewConfig.preview.showAnchorSphere || support.avoided) {
                context.fill(ax - 2, az - 2, ax + 3, az + 3, color);
                if (support.avoided) {
                    drawMapLine(context, ax - 3, az - 3, ax + 3, az + 3, color, 1);
                    drawMapLine(context, ax - 3, az + 3, ax + 3, az - 3, color, 1);
                }
            }
            if (hover) {
                String info = tr("editor.mtr_catenary_tool.support_info", support.index + 1,
                        support.heightLabel(), support.staggerLabel(), support.spacingLabel(),
                        support.locked ? tr("editor.mtr_catenary_tool.support_locked_suffix") : "");
                info += " | " + tr("editor.mtr_catenary_tool.support_env_label",
                        tr(support.environment.translationKey()),
                        tr("settings.mtr_catenary_tool.mapping.part." + support.kind),
                        support.avoided ? tr("editor.mtr_catenary_tool.support_avoided_suffix") : "");
                info = textRenderer.trimToWidth(info, Math.max(40, viewW - 16));
                int tw = textRenderer.getWidth(info) + 8;
                int bx = Math.max(viewX + 4, Math.min(viewX + viewW - tw - 4, px + 6));
                int by = Math.max(viewY + 4, Math.min(viewY + viewH - 18, pz - 18));
                MtrTechTheme.drawRoundedFill(context, bx, by, tw, 14, 3, 0xDD0D1218);
                context.drawTextWithShadow(textRenderer, info, bx + 4, by + 3, MtrTechTheme.TEXT_PRIMARY);
            }
        }
    }

    private void drawGrid(DrawContext context) {
        int step = scale < 1.5 ? 16 : scale < 4 ? 8 : scale < 9 ? 4 : 2;
        double minX = screenToWorldX(viewX);
        double maxX = screenToWorldX(viewX + viewW);
        double minZ = screenToWorldZ(viewY);
        double maxZ = screenToWorldZ(viewY + viewH);
        for (int gx = (int) Math.floor(minX / step) * step; gx <= maxX; gx += step) {
            int sx = (int) Math.round(worldToScreenX(gx));
            int c = gx % (step * 4) == 0 ? 0x553A4A5C : 0x283A4A5C;
            context.fill(sx, viewY, sx + 1, viewY + viewH, c);
        }
        for (int gz = (int) Math.floor(minZ / step) * step; gz <= maxZ; gz += step) {
            int sz = (int) Math.round(worldToScreenZ(gz));
            int c = gz % (step * 4) == 0 ? 0x553A4A5C : 0x283A4A5C;
            context.fill(viewX, sz, viewX + viewW, sz + 1, c);
        }
    }

    private void drawHoverBlock(DrawContext context) {
        if (!hoverValid || !isInsideView(mouseX, mouseY)) {
            return;
        }
        int sx = (int) Math.round(worldToScreenX(hoverBlockX));
        int ex = (int) Math.round(worldToScreenX(hoverBlockX + 1));
        int sz = (int) Math.round(worldToScreenZ(hoverBlockZ));
        int ez = (int) Math.round(worldToScreenZ(hoverBlockZ + 1));
        context.fill(sx, sz, ex, ez, 0x3338BDF8);
        context.drawBorder(sx, sz, Math.max(1, ex - sx), Math.max(1, ez - sz), MtrTechTheme.ACCENT);
        // 指针十字
        context.fill((int) mouseX - 5, (int) mouseY, (int) mouseX + 6, (int) mouseY + 1, 0xCC38BDF8);
        context.fill((int) mouseX, (int) mouseY - 5, (int) mouseX + 1, (int) mouseY + 6, 0xCC38BDF8);

        String label = hoverBlockName + "  " + hoverBlockX + " " + hoverBlockY + " " + hoverBlockZ;
        int tw = Math.min(viewW - 12, textRenderer.getWidth(label) + 8);
        int bx = viewX + 4;
        int by = viewY + viewH - 16;
        MtrTechTheme.drawRoundedFill(context, bx, by, tw, 14, 3, 0xCC0D1218);
        drawTrimmed(context, label, bx + 4, by + 3, tw - 8, MtrTechTheme.TEXT_PRIMARY);
    }

    private void drawPendingLine(DrawContext context) {
        if (!pendingPoint) {
            return;
        }
        CatenaryConfig.Preview preview = CatenaryConfig.get().preview;
        int color = MtrTechTheme.withOpacity(
                MtrTechTheme.parseHex(preview.highlightColor, MtrTechTheme.ACCENT), preview.ghostOpacity);
        int sx = (int) Math.round(worldToScreenX(pendingX));
        int sz = (int) Math.round(worldToScreenZ(pendingZ));
        PickPoint target = isInsideView(mouseX, mouseY) ? pickPoint(mouseX, mouseY) : null;
        if (target != null) {
            List<double[]> points = EditorState.previewGeometry(pendingX, pendingY, pendingZ,
                    target.x(), target.y(), target.z());
            if (points.size() >= 2) {
                int prevX = (int) Math.round(worldToScreenX(points.get(0)[0]));
                int prevZ = (int) Math.round(worldToScreenZ(points.get(0)[2]));
                for (int i = 1; i < points.size(); i++) {
                    int px = (int) Math.round(worldToScreenX(points.get(i)[0]));
                    int pz = (int) Math.round(worldToScreenZ(points.get(i)[2]));
                    drawMapLine(context, prevX, prevZ, px, pz, color, 2);
                    prevX = px;
                    prevZ = pz;
                }
            } else {
                drawMapLine(context, sx, sz, (int) Math.round(worldToScreenX(target.x())),
                        (int) Math.round(worldToScreenZ(target.z())), color, 2);
            }
        }
        context.fill(sx - 4, sz - 4, sx + 5, sz + 5, MtrTechTheme.WARNING);
        context.fill(sx - 2, sz - 2, sx + 3, sz + 3, color);
    }

    private void drawGhostPreview(DrawContext context) {
        if (EditorState.getTool() == EditorState.Tool.SELECT || pendingPoint) {
            return;
        }
        CatenaryConfig.Preview preview = CatenaryConfig.get().preview;
        int color = MtrTechTheme.withOpacity(
                MtrTechTheme.parseHex(preview.catenaryColor, MtrTechTheme.SUCCESS), preview.ghostOpacity);
        context.fill((int) mouseX - 3, (int) mouseY, (int) mouseX + 4, (int) mouseY + 1, color);
        context.fill((int) mouseX, (int) mouseY - 3, (int) mouseX + 1, (int) mouseY + 4, color);
    }

    private void drawBoxSelection(DrawContext context) {
        if (!boxSelecting) {
            return;
        }
        int x1 = Math.min(boxStartScreenX, boxCurrentX);
        int y1 = Math.min(boxStartScreenY, boxCurrentY);
        int x2 = Math.max(boxStartScreenX, boxCurrentX);
        int y2 = Math.max(boxStartScreenY, boxCurrentY);
        int highlightColor = MtrTechTheme.parseHex(CatenaryConfig.get().preview.highlightColor, MtrTechTheme.ACCENT);
        context.fill(x1, y1, x2, y2, MtrTechTheme.withOpacity(highlightColor, 0.14));
        context.drawBorder(x1, y1, x2 - x1, y2 - y1, highlightColor);
    }

    private void drawViewBadge(DrawContext context) {
        String zoom = tr("editor.mtr_catenary_tool.zoom_badge", String.format(Locale.ROOT, "%.2f", scale));
        int tw = textRenderer.getWidth(zoom);
        context.fill(viewX + viewW - tw - 8, viewY + viewH - 15, viewX + viewW, viewY + viewH, 0xAA0A0F15);
        context.drawTextWithShadow(textRenderer, zoom, viewX + viewW - tw - 4, viewY + viewH - 12, MtrTechTheme.TEXT_SECONDARY);
    }

    private void drawContextMenu(DrawContext context) {
        if (!menuOpen) {
            return;
        }
        int h = menuEntries.size() * menuItemH + 6;
        MtrTechTheme.drawRoundedPanel(context, menuX, menuY, menuW, h, 5, 0xF01A222D, MtrTechTheme.ACCENT);
        for (int i = 0; i < menuEntries.size(); i++) {
            MenuEntry entry = menuEntries.get(i);
            int iy = menuY + 3 + i * menuItemH;
            boolean hover = mouseX >= menuX && mouseX <= menuX + menuW && mouseY >= iy && mouseY <= iy + menuItemH;
            if (hover) {
                context.fill(menuX + 2, iy, menuX + menuW - 2, iy + menuItemH, MtrTechTheme.BUTTON_HOVER);
            }
            int color = entry.danger() ? MtrTechTheme.ERROR : MtrTechTheme.TEXT_PRIMARY;
            context.drawTextWithShadow(textRenderer, entry.label(), menuX + 8, iy + (menuItemH - 9) / 2, color);
        }
    }

    private void drawButtons(DrawContext context) {
        String clearLabel = tr("editor.mtr_catenary_tool.clear");
        for (UiButton b : buttons) {
            boolean hover = b.contains(mouseX, mouseY);
            int fill = b.active() ? MtrTechTheme.BUTTON_ACTIVE : (hover ? MtrTechTheme.BUTTON_HOVER : MtrTechTheme.BUTTON_BG);
            int border = b.danger() ? MtrTechTheme.ERROR : (b.active() ? MtrTechTheme.ACCENT : MtrTechTheme.BORDER);
            if (b.danger() && clearConfirmPending && System.currentTimeMillis() < clearConfirmUntil
                    && b.label().equals(clearLabel)) {
                fill = 0x66EF4444;
                border = MtrTechTheme.WARNING;
            }
            MtrTechTheme.drawRoundedPanel(context, b.x(), b.y(), b.w(), b.h(), 4, fill, border);
            String label = b.label();
            if (clearConfirmPending && System.currentTimeMillis() < clearConfirmUntil && label.equals(clearLabel)) {
                label = tr("editor.mtr_catenary_tool.clear_confirm_short");
            }
            int tw = textRenderer.getWidth(label);
            int color = b.active() ? MtrTechTheme.ACCENT : (b.danger() ? MtrTechTheme.ERROR : MtrTechTheme.TEXT_PRIMARY);
            if (tw > b.w() - 4) {
                label = textRenderer.trimToWidth(label, b.w() - 5);
                tw = textRenderer.getWidth(label);
            }
            context.drawTextWithShadow(textRenderer, label, b.x() + (b.w() - tw) / 2, b.y() + (b.h() - textRenderer.fontHeight) / 2, color);
        }
    }

    private void drawNotice(DrawContext context) {
        String msg = EditorState.getStatusMessage();
        if (msg == null || msg.isEmpty()) {
            return;
        }
        int maxW = Math.max(40, viewW - 8);
        String shown = textRenderer.trimToWidth(msg, maxW - 8);
        int tw = textRenderer.getWidth(shown) + 8;
        int x = viewX + 4;
        int y = viewY + 4;
        MtrTechTheme.drawRoundedFill(context, x, y, tw, 14, 3, 0xCC0D1218);
        context.drawTextWithShadow(textRenderer, shown, x + 4, y + 3,
                MtrTechTheme.parseHex(CatenaryConfig.get().preview.warningColor, MtrTechTheme.WARNING));
    }

    private void drawTrimmed(DrawContext context, String text, int x, int y, int maxWidth, int color) {
        if (text == null || maxWidth <= 0) {
            return;
        }
        String shown = textRenderer.getWidth(text) > maxWidth ? textRenderer.trimToWidth(text, maxWidth) : text;
        context.drawTextWithShadow(textRenderer, shown, x, y, color);
    }

    private void drawMapLine(DrawContext context, int x1, int y1, int x2, int y2, int color, int thickness) {
        int dx = Math.abs(x2 - x1);
        int dy = Math.abs(y2 - y1);
        int steps = Math.max(dx, dy);
        if (steps == 0) {
            context.fill(x1 - thickness / 2, y1 - thickness / 2, x1 + thickness / 2 + 1, y1 + thickness / 2 + 1, color);
            return;
        }
        int half = Math.max(0, thickness / 2);
        for (int i = 0; i <= steps; i++) {
            int px = x1 + (x2 - x1) * i / steps;
            int py = y1 + (y2 - y1) * i / steps;
            context.fill(px - half, py - half, px + half + 1, py + half + 1, color);
        }
    }

    @Override
    public boolean mouseClicked(double mx, double my, int button) {
        this.mouseX = mx;
        this.mouseY = my;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            leftButtonDown = true;
            leftPressStart = 0L;
            leftMoved = false;
            longPressFired = false;
        } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            rightButtonDown = true;
        }
        if (leftButtonDown && rightButtonDown && isInsideView(mx, my) && !menuOpen) {
            beginGesture(mx, my);
            return true;
        }
        if (menuOpen) {
            if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
                int h = menuEntries.size() * menuItemH + 6;
                if (mx >= menuX && mx <= menuX + menuW && my >= menuY && my <= menuY + h) {
                    int idx = (int) ((my - menuY - 3) / menuItemH);
                    if (idx >= 0 && idx < menuEntries.size()) {
                        MenuEntry entry = menuEntries.get(idx);
                        menuOpen = false;
                        entry.action().run();
                    }
                }
            }
            menuOpen = false;
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            rebuildButtons();
            for (UiButton b : buttons) {
                if (b.contains(mx, my)) {
                    b.action().run();
                    return true;
                }
            }
        }
        if (!isInsideView(mx, my)) {
            return super.mouseClicked(mx, my, button);
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            leftPressStart = System.currentTimeMillis();
            leftPressX = (int) mx;
            leftPressY = (int) my;
            leftMoved = false;
            longPressFired = false;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            NodeHit hit = nearestNode(mx, my, 12.0);
            if (hit != null) {
                selectedNodeSegmentId = hit.segmentId();
                selectedNodeId = hit.nodeId();
                EditorState.selectSegment(hit.segmentId());
                nodeDragging = true;
                dragMoved = false;
                dragHistoryPushed = false;
                dragSegmentId = hit.segmentId();
                dragNodeId = hit.nodeId();
                dragNodeX = hit.node().x;
                dragNodeY = hit.node().y;
                dragNodeZ = hit.node().z;
                dragNodeYaw = hit.node().yaw;
                dragNodePitch = hit.node().pitch;
                dragNodeStartX = hit.node().x;
                dragNodeStartZ = hit.node().z;
                dragStartScreenX = (int) mx;
                dragStartScreenY = (int) my;
                return true;
            }
            EditorState.Support supportHit = EditorState.nearestSupport(screenToWorldX(mx), screenToWorldZ(my),
                    Math.max(2.0, 12.0 / scale));
            if (supportHit != null) {
                if (supportHit.locked) {
                    EditorState.selectSegment(supportHit.segmentId);
                    setNoticeRaw(tr("editor.mtr_catenary_tool.support_locked_drag", supportHit.index + 1));
                    return true;
                }
                dragSupportSegmentId = supportHit.segmentId;
                dragSupportIndex = supportHit.index;
                dragSupportLocked = supportHit.locked;
                dragSupportMoved = false;
                dragSupportHistoryPushed = false;
                dragSupportStartWorldX = screenToWorldX(mx);
                dragSupportStartWorldZ = screenToWorldZ(my);
                dragSupportStartScreenX = (int) mx;
                dragSupportStartScreenY = (int) my;
                EditorState.DraftSegment supportSegment = EditorState.getSegment(supportHit.segmentId);
                EditorState.DraftSupportOverride override = supportSegment == null ? null
                        : EditorState.findOverride(supportSegment, supportHit.index);
                dragSupportBaseOffsetX = override == null ? 0.0 : override.offsetX;
                dragSupportBaseOffsetY = override == null ? 0.0 : override.offsetY;
                dragSupportBaseOffsetZ = override == null ? 0.0 : override.offsetZ;
                dragSupportYawOffset = override == null ? 0.0 : override.yawOffset;
                EditorState.selectSegment(supportHit.segmentId);
                return true;
            }
            Long segId = nearestSegment(mx, my, 10.0);
            if (segId != null) {
                selectedNodeSegmentId = -1;
                selectedNodeId = -1;
                if (hasShiftDown()) {
                    EditorState.toggleSegmentSelection(segId);
                } else {
                    EditorState.selectSegment(segId);
                }
                return true;
            }
            if (hasShiftDown()) {
                boxSelecting = true;
                boxShift = true;
                boxStartScreenX = (int) mx;
                boxStartScreenY = (int) my;
                boxCurrentX = (int) mx;
                boxCurrentY = (int) my;
                boxStartWorldX = screenToWorldX(mx);
                boxStartWorldZ = screenToWorldZ(my);
                return true;
            }
            handleTwoPointClick(mx, my);
            return true;
        }
        if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT || button == GLFW.GLFW_MOUSE_BUTTON_MIDDLE) {
            panning = true;
            panWasRight = button == GLFW.GLFW_MOUSE_BUTTON_RIGHT;
            panStartCenterX = centerX;
            panStartCenterZ = centerZ;
            panStartScreenX = (int) mx;
            panStartScreenY = (int) my;
            rightPressX = (int) mx;
            rightPressY = (int) my;
            return true;
        }
        return super.mouseClicked(mx, my, button);
    }

    private void handleTwoPointClick(double mx, double my) {
        PickPoint point = pickPoint(mx, my);
        if (!pendingPoint) {
            pendingPoint = true;
            pendingX = point.x();
            pendingY = point.y();
            pendingZ = point.z();
            if (point.snapSegmentId() >= 0
                    && EditorState.isSegmentEndpoint(point.snapSegmentId(), point.snapNodeId())) {
                pendingContinueSegmentId = point.snapSegmentId();
                pendingContinueNodeId = point.snapNodeId();
            } else {
                pendingContinueSegmentId = -1;
                pendingContinueNodeId = -1;
            }
            setNoticeRaw(tr("editor.mtr_catenary_tool.pending_start",
                    String.format(Locale.ROOT, "%.1f", pendingX),
                    String.format(Locale.ROOT, "%.1f", pendingY),
                    String.format(Locale.ROOT, "%.1f", pendingZ)));
            return;
        }
        double x1 = pendingX;
        double y1 = pendingY;
        double z1 = pendingZ;
        double x2 = point.x();
        double y2 = point.y();
        double z2 = point.z();
        long continueSegment = pendingContinueSegmentId;
        long continueNode = pendingContinueNodeId;
        pendingPoint = false;
        pendingContinueSegmentId = -1;
        pendingContinueNodeId = -1;
        if (Math.hypot(x2 - x1, z2 - z1) < 0.25) {
            setNoticeRaw(tr("editor.mtr_catenary_tool.two_point_coincident"));
            return;
        }
        String preset = EditorState.getStyleId();
        boolean continuous = continueSegment >= 0 && EditorState.isSegmentEndpoint(continueSegment, continueNode);
        long id = continuous
                ? EditorState.extendPathSegment(continueSegment, x1, y1, z1, x2, y2, z2)
                : EditorState.createPathSegment(x1, y1, z1, x2, y2, z2, preset);
        if (id < 0) {
            setNoticeRaw(tr("editor.mtr_catenary_tool.create_path_failed"));
            return;
        }
        selectedNodeSegmentId = -1;
        selectedNodeId = -1;
        EditorState.selectSegment(id);
        String modeName = tr(EditorState.getGeometryMode().translationKey());
        setNoticeRaw(tr(continuous ? "editor.mtr_catenary_tool.path_extended" : "editor.mtr_catenary_tool.path_created",
                id, EditorState.styleName(preset), modeName));
    }

    private PickPoint pickPoint(double sx, double sy) {
        double wx = screenToWorldX(sx);
        double wz = screenToWorldZ(sy);
        double wy = defaultY();
        if (EditorState.isSnapNodes()) {
            NodeHit hit = nearestNode(sx, sy, 10.0);
            if (hit != null) {
                return new PickPoint(hit.node().x, hit.node().y, hit.node().z, hit.segmentId(), hit.nodeId());
            }
        }
        if (EditorState.isSnapAnchors()) {
            EditorState.Support support = EditorState.nearestSupport(wx, wz, Math.max(1.5, 10.0 / scale));
            if (support != null) {
                return new PickPoint(support.anchorX, support.anchorY, support.anchorZ, -1, -1);
            }
        }
        boolean blockHit = false;
        if (client != null && client.world != null) {
            int bx = (int) Math.floor(wx);
            int bz = (int) Math.floor(wz);
            if (client.world.isChunkLoaded(bx >> 4, bz >> 4)) {
                int top = client.world.getTopY(Heightmap.Type.MOTION_BLOCKING, bx, bz);
                int by = Math.max(client.world.getBottomY(), top - 1);
                BlockState state = client.world.getBlockState(new BlockPos(bx, by, bz));
                if (!state.isAir()) {
                    wx = bx + 0.5;
                    wz = bz + 0.5;
                    wy = top;
                    blockHit = true;
                }
            }
        }
        if (EditorState.isSnapGrid() && !blockHit) {
            wx = Math.floor(wx) + 0.5;
            wz = Math.floor(wz) + 0.5;
        }
        if (EditorState.isSnapHeight()) {
            wy = Math.round(wy);
        }
        return new PickPoint(wx, wy, wz, -1, -1);
    }

    @Override
    public boolean mouseDragged(double mx, double my, int button, double deltaX, double deltaY) {
        this.mouseX = mx;
        this.mouseY = my;
        if (gestureActive) {
            updateGesture(mx, my);
            return true;
        }
        if (leftButtonDown && Math.hypot(mx - leftPressX, my - leftPressY) > 4.0) {
            leftMoved = true;
        }
        if (dragSupportSegmentId >= 0 && dragSupportIndex >= 0) {
            if (Math.hypot(mx - dragSupportStartScreenX, my - dragSupportStartScreenY) > 2.0) {
                dragSupportMoved = true;
            }
            if (dragSupportMoved) {
                double dx = screenToWorldX(mx) - dragSupportStartWorldX;
                double dz = screenToWorldZ(my) - dragSupportStartWorldZ;
                double dy = (dragSupportStartScreenY - my) / scale;
                if (!dragSupportHistoryPushed) {
                    EditorState.pushHistory();
                    dragSupportHistoryPushed = true;
                }
                EditorState.setSupportOverrideSilent(dragSupportSegmentId, dragSupportIndex,
                        dragSupportBaseOffsetX + dx, dragSupportBaseOffsetY + dy,
                        dragSupportBaseOffsetZ + dz, dragSupportYawOffset, dragSupportLocked);
            }
            return true;
        }
        if (nodeDragging) {
            if (Math.hypot(mx - dragStartScreenX, my - dragStartScreenY) > 3.0) {
                dragMoved = true;
            }
            if (dragMoved) {
                double wx = screenToWorldX(mx);
                double wz = screenToWorldZ(my);
                if (hoverValid) {
                    wx = hoverBlockX + 0.5;
                    wz = hoverBlockZ + 0.5;
                }
                if (!dragHistoryPushed) {
                    EditorState.pushHistory();
                    dragHistoryPushed = true;
                }
                dragNodeX = wx;
                dragNodeZ = wz;
                EditorState.updateNodeSilent(dragSegmentId, dragNodeId, dragNodeX, dragNodeY, dragNodeZ,
                        dragNodeYaw, dragNodePitch);
            }
            return true;
        }
        if (panning) {
            centerX = (int) Math.round(panStartCenterX - (mx - panStartScreenX) / scale);
            centerZ = (int) Math.round(panStartCenterZ - (my - panStartScreenY) / scale);
            return true;
        }
        if (boxSelecting) {
            boxCurrentX = (int) Math.max(viewX, Math.min(viewX + viewW, mx));
            boxCurrentY = (int) Math.max(viewY, Math.min(viewY + viewH, my));
            return true;
        }
        return super.mouseDragged(mx, my, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseReleased(double mx, double my, int button) {
        this.mouseX = mx;
        this.mouseY = my;
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            leftButtonDown = false;
            leftPressStart = 0L;
        } else if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT) {
            rightButtonDown = false;
        }
        if (gestureActive) {
            finishGesture();
            leftButtonDown = false;
            rightButtonDown = false;
            return true;
        }
        if (longPressFired && button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            longPressFired = false;
            nodeDragging = false;
            dragMoved = false;
            dragSupportSegmentId = -1;
            dragSupportIndex = -1;
            boxSelecting = false;
            panning = false;
            return true;
        }
        if (dragSupportSegmentId >= 0 && dragSupportIndex >= 0) {
            if (dragSupportMoved) {
                setNoticeRaw(tr("editor.mtr_catenary_tool.support_adjusted", dragSupportIndex + 1));
            }
            dragSupportSegmentId = -1;
            dragSupportIndex = -1;
            dragSupportMoved = false;
            dragSupportHistoryPushed = false;
            return true;
        }
        if (nodeDragging) {
            if (dragMoved) {
                long finalSegment = dragSegmentId;
                long finalNode = dragNodeId;
                double finalX = dragNodeX;
                double finalY = dragNodeY;
                double finalZ = dragNodeZ;
                double dx = finalX - dragNodeStartX;
                double dz = finalZ - dragNodeStartZ;
                double yaw = Math.hypot(dx, dz) < 1.0e-4 ? dragNodeYaw
                        : Math.toDegrees(Math.atan2(dx, dz));
                EditorState.updateNodeSilent(finalSegment, finalNode, finalX, finalY, finalZ,
                        EditorState.snapYaw(Double.isNaN(yaw) ? dragNodeYaw : yaw), dragNodePitch);
            }
            nodeDragging = false;
            dragMoved = false;
            dragHistoryPushed = false;
            return true;
        }
        if (panning) {
            panning = false;
            double moved = Math.hypot(mx - rightPressX, my - rightPressY);
            if (button == GLFW.GLFW_MOUSE_BUTTON_RIGHT && panWasRight && moved < 5.0) {
                EditorState.Support clickedSupport = isInsideView(mx, my)
                        ? EditorState.nearestSupport(screenToWorldX(mx), screenToWorldZ(my),
                        Math.max(2.0, 12.0 / scale)) : null;
                if (clickedSupport != null) {
                    pendingPoint = false;
                    EditorState.toggleSupportLock(clickedSupport.segmentId, clickedSupport.index);
                    setNoticeRaw(clickedSupport.locked
                            ? tr("editor.mtr_catenary_tool.support_unlocked", clickedSupport.index + 1)
                            : tr("editor.mtr_catenary_tool.support_locked", clickedSupport.index + 1));
                } else if (pendingPoint) {
                    pendingPoint = false;
                    pendingContinueSegmentId = -1;
                    pendingContinueNodeId = -1;
                    setNoticeRaw(tr("editor.mtr_catenary_tool.pending_cancelled"));
                } else if (isInsideView(mx, my)) {
                    Long segId = nearestSegment(mx, my, 12.0);
                    if (segId != null) {
                        openContextMenu(segId, (int) mx, (int) my);
                    }
                }
            }
            return true;
        }
        if (boxSelecting) {
            boxSelecting = false;
            if (Math.hypot(mx - boxStartScreenX, my - boxStartScreenY) < 5.0) {
                if (!boxShift) {
                    EditorState.clearSelection();
                    selectedNodeId = -1;
                    selectedNodeSegmentId = -1;
                }
            } else {
                double x1 = Math.min(boxStartWorldX, screenToWorldX(mx));
                double x2 = Math.max(boxStartWorldX, screenToWorldX(mx));
                double z1 = Math.min(boxStartWorldZ, screenToWorldZ(my));
                double z2 = Math.max(boxStartWorldZ, screenToWorldZ(my));
                EditorState.selectInBox(x1, x2, z1, z2, boxShift);
            }
            return true;
        }
        return super.mouseReleased(mx, my, button);
    }

    @Override
    public boolean mouseScrolled(double mx, double my, double amount) {
        double beforeX = screenToWorldX(mx);
        double beforeZ = screenToWorldZ(my);
        double factor = amount > 0 ? 1.15 : 1.0 / 1.15;
        double next = Math.max(0.25, Math.min(32.0, scale * factor));
        if (next == scale) {
            return true;
        }
        scale = next;
        double afterX = screenToWorldX(mx);
        double afterZ = screenToWorldZ(my);
        centerX = (int) Math.round(centerX + (beforeX - afterX));
        centerZ = (int) Math.round(centerZ + (beforeZ - afterZ));
        return true;
    }

    private void openContextMenu(long segId, int mx, int my) {
        menuSegmentId = segId;
        menuEntries.clear();
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_apply_style"), () -> {
            String style = EditorState.getStyleId();
            EditorState.setSegmentStyle(segId, style);
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_style_applied", EditorState.styleName(style)));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_lay_all"), () -> {
            EditorState.selectSegment(segId);
            selectedNodeSegmentId = -1;
            selectedNodeId = -1;
            confirmGenerate();
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_cycle_style"), () -> {
            String next = EditorState.cycleSegmentStyle(segId);
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_segment_style", EditorState.styleName(next)));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_cycle_group"), () -> {
            String group = EditorState.cycleSegmentGroup(segId);
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_group", EditorState.groupDisplayName(group)));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_forced_form"), () -> {
            String form = EditorState.cycleSegmentForcedForm(segId);
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_forced_form", EditorState.forcedFormDisplay(form)));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_add_connector"), () -> {
            long connectorId = EditorState.addConnectorAt(segId, screenToWorldX(mx), screenToWorldZ(my));
            setNoticeRaw(connectorId >= 0
                    ? tr("editor.mtr_catenary_tool.notice_connector_added")
                    : tr("editor.mtr_catenary_tool.notice_connector_add_failed"));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_remove_connector"), () -> {
            long removed = EditorState.removeNearestConnector(segId, screenToWorldX(mx), screenToWorldZ(my),
                    Math.max(2.0, 14.0 / scale));
            setNoticeRaw(removed >= 0
                    ? tr("editor.mtr_catenary_tool.notice_connector_removed")
                    : tr("editor.mtr_catenary_tool.notice_no_connector"));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_connector_prev"), () -> {
            boolean moved = EditorState.moveNearestConnector(segId, screenToWorldX(mx), screenToWorldZ(my),
                    Math.max(2.0, 14.0 / scale), -1);
            setNoticeRaw(moved
                    ? tr("editor.mtr_catenary_tool.notice_connector_moved")
                    : tr("editor.mtr_catenary_tool.notice_no_connector"));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_connector_next"), () -> {
            boolean moved = EditorState.moveNearestConnector(segId, screenToWorldX(mx), screenToWorldZ(my),
                    Math.max(2.0, 14.0 / scale), 1);
            setNoticeRaw(moved
                    ? tr("editor.mtr_catenary_tool.notice_connector_moved")
                    : tr("editor.mtr_catenary_tool.notice_no_connector"));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_reset_connectors"), () -> {
            boolean reset = EditorState.clearCustomConnectors(segId);
            setNoticeRaw(reset
                    ? tr("editor.mtr_catenary_tool.notice_connector_reset")
                    : tr("editor.mtr_catenary_tool.notice_connectors_auto"));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_add_node"), () -> {
            addNodeAt(mx, my);
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_flip_curve"), () -> {
            if (EditorState.flipSegmentCurve(segId)) {
                setNoticeRaw(tr("editor.mtr_catenary_tool.notice_curve_flipped_side"));
            }
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_reverse"), () -> {
            if (EditorState.reverseSegment(segId)) {
                setNoticeRaw(tr("editor.mtr_catenary_tool.notice_path_reversed", segId));
            }
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_recompute"), () -> {
            EditorState.selectSegment(segId);
            setNoticeRaw(EditorState.recomputeSegment(segId)
                    ? tr("editor.mtr_catenary_tool.notice_path_recomputed", segId)
                    : tr("editor.mtr_catenary_tool.notice_recompute_failed"));
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_auto_fix"), () -> {
            EditorState.selectSegment(segId);
            runAutoFix();
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_numeric"), () -> {
            EditorState.selectSegment(segId);
            openNumericEdit();
        }, false));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_delete_path"), () -> {
            if (client != null) {
                client.setScreen(new ConfirmActionScreen(this,
                        Text.translatable("editor.mtr_catenary_tool.confirm_delete_title"),
                        Text.translatable("editor.mtr_catenary_tool.confirm_delete_path", segId),
                        () -> {
                            EditorState.removeSegment(segId);
                            selectedNodeSegmentId = -1;
                            selectedNodeId = -1;
                            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_path_deleted", segId));
                        }));
            }
        }, true));
        menuEntries.add(new MenuEntry(tr("editor.mtr_catenary_tool.menu_cancel"), () -> {
        }, false));
        menuX = Math.max(2, Math.min(width - menuW - 2, mx));
        menuItemH = Math.max(18, Math.min(30, (height - 8) / Math.max(1, menuEntries.size())));
        int totalH = menuEntries.size() * menuItemH + 6;
        menuY = Math.max(2, Math.min(height - totalH - 2, my));
        menuOpen = true;
    }

    private void addNodeAt(int sx, int sy) {
        Long segId = nearestSegment(sx, sy, 14.0);
        if (segId == null) {
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_no_path_nearby"));
            return;
        }
        EditorState.DraftSegment segment = EditorState.getSegment(segId);
        if (segment == null || segment.nodes.isEmpty()) {
            return;
        }
        double[] point = pickPoint(sx, sy).xyz();
        double wx = point[0];
        double wy = point[1];
        double wz = point[2];
        EditorState.DraftNode nearest = null;
        double best = Double.MAX_VALUE;
        for (EditorState.DraftNode node : segment.nodes) {
            double d = Math.hypot(node.x - wx, node.z - wz);
            if (d < best) {
                best = d;
                nearest = node;
            }
        }
        if (nearest != null) {
            wy = nearest.y;
        }
        double yaw = nearest == null ? 0.0 : Math.toDegrees(Math.atan2(wx - nearest.x, wz - nearest.z));
        long nodeId = EditorState.addNode(segId, wx, wy, wz, EditorState.snapYaw(Double.isNaN(yaw) ? 0.0 : yaw), 0.0);
        if (nodeId >= 0) {
            EditorState.selectSegment(segId);
            selectedNodeSegmentId = segId;
            selectedNodeId = nodeId;
            setNoticeRaw(tr("editor.mtr_catenary_tool.node_added"));
        }
    }

    private NodeHit nearestNode(double sx, double sy, double maxDist) {
        NodeHit best = null;
        double bestDist = maxDist;
        for (EditorState.DraftSegment segment : EditorState.getSegments()) {
            for (EditorState.DraftNode node : segment.nodes) {
                double nx = worldToScreenX(node.x);
                double nz = worldToScreenZ(node.z);
                double d = Math.hypot(nx - sx, nz - sy);
                if (d <= bestDist) {
                    bestDist = d;
                    best = new NodeHit(segment.id, node.id, node, nx, nz);
                }
            }
        }
        return best;
    }

    private Long nearestSegment(double sx, double sy, double maxDist) {
        Long bestId = null;
        double bestDist = maxDist;
        for (EditorState.DraftSegment segment : EditorState.getSegments()) {
            for (int i = 1; i < segment.nodes.size(); i++) {
                EditorState.DraftNode a = segment.nodes.get(i - 1);
                EditorState.DraftNode b = segment.nodes.get(i);
                double ax = worldToScreenX(a.x);
                double ay = worldToScreenZ(a.z);
                double bx = worldToScreenX(b.x);
                double by = worldToScreenZ(b.z);
                double d = distanceToSegment(sx, sy, ax, ay, bx, by);
                if (d <= bestDist) {
                    bestDist = d;
                    bestId = segment.id;
                }
            }
            if (segment.nodes.size() == 1) {
                EditorState.DraftNode only = segment.nodes.get(0);
                double d = Math.hypot(worldToScreenX(only.x) - sx, worldToScreenZ(only.z) - sy);
                if (d <= bestDist) {
                    bestDist = d;
                    bestId = segment.id;
                }
            }
        }
        return bestId;
    }

    private double distanceToSegment(double px, double py, double ax, double ay, double bx, double by) {
        double vx = bx - ax;
        double vy = by - ay;
        double len2 = vx * vx + vy * vy;
        if (len2 < 1e-6) {
            return Math.hypot(px - ax, py - ay);
        }
        double t = ((px - ax) * vx + (py - ay) * vy) / len2;
        t = Math.max(0.0, Math.min(1.0, t));
        double cx = ax + t * vx;
        double cy = ay + t * vy;
        return Math.hypot(px - cx, py - cy);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_ESCAPE) {
            if (menuOpen) {
                menuOpen = false;
                return true;
            }
            if (pendingPoint) {
                pendingPoint = false;
                pendingContinueSegmentId = -1;
                pendingContinueNodeId = -1;
                setNoticeRaw(tr("editor.mtr_catenary_tool.pending_cancelled"));
                return true;
            }
        }
        if (keyCode == GLFW.GLFW_KEY_G) {
            EditorState.GeometryMode mode = EditorState.cycleGeometryMode();
            setNoticeRaw(tr("editor.mtr_catenary_tool.notice_geometry_mode", tr(mode.translationKey())));
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DELETE || keyCode == GLFW.GLFW_KEY_BACKSPACE) {
            deleteSelection();
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_F) {
            fitView();
            return true;
        }
        if (hasControlDown()) {
            if (keyCode == GLFW.GLFW_KEY_Z) {
                if (hasShiftDown()) {
                    EditorState.redo();
                } else {
                    EditorState.undo();
                }
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_Y) {
                EditorState.redo();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_A) {
                EditorState.selectAll();
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_C) {
                EditorState.copySelected();
                setNoticeRaw(tr("editor.mtr_catenary_tool.copied"));
                return true;
            }
            if (keyCode == GLFW.GLFW_KEY_V) {
                EditorState.pasteClipboard(4.0, 0.0, 4.0);
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public void close() {
        EditorState.saveDraft();
        restoreCamera();
        if (client != null) {
            client.setScreen(parent);
        }
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private record NodeHit(long segmentId, long nodeId, EditorState.DraftNode node, double screenX, double screenY) {
    }

    private record PickPoint(double x, double y, double z, long snapSegmentId, long snapNodeId) {
        double[] xyz() {
            return new double[]{x, y, z};
        }
    }
}