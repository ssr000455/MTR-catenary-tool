package org.mtr.catenarytool.client.screen;

import net.minecraft.client.gui.DrawContext;
import net.minecraft.client.gui.screen.Screen;
import net.minecraft.text.Text;
import org.lwjgl.glfw.GLFW;
import org.mtr.catenarytool.client.EditorState;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 俯视规划地图骨架：跨未加载区块规划，支持缩放与平移。
 */
public final class MapScreen extends Screen {

    private final Screen parent;

    private double centerX = 0.0;
    private double centerZ = 0.0;
    private double zoom = 1.0;
    private boolean dragging = false;
    private double lastMouseX;
    private double lastMouseY;

    public MapScreen() {
        this(null);
    }

    public MapScreen(Screen parent) {
        super(Text.translatable("screen.mtr_catenary_tool.map"));
        this.parent = parent;
    }

    @Override
    public void close() {
        if (client != null) {
            client.setScreen(parent);
        }
    }

    @Override
    protected void init() {
        EditorState.setMapPreview(true);
        List<EditorState.DraftSegment> segments = EditorState.getSegments();
        double minX = Double.MAX_VALUE;
        double maxX = -Double.MAX_VALUE;
        double minZ = Double.MAX_VALUE;
        double maxZ = -Double.MAX_VALUE;
        boolean any = false;
        for (EditorState.DraftSegment segment : segments) {
            for (EditorState.DraftNode node : segment.nodes) {
                any = true;
                minX = Math.min(minX, node.x);
                maxX = Math.max(maxX, node.x);
                minZ = Math.min(minZ, node.z);
                maxZ = Math.max(maxZ, node.z);
            }
        }
        if (any) {
            centerX = (minX + maxX) / 2.0;
            centerZ = (minZ + maxZ) / 2.0;
            double spanX = Math.max(1.0, maxX - minX + 32.0);
            double spanZ = Math.max(1.0, maxZ - minZ + 32.0);
            double fit = Math.min((width - 32.0) / spanX, (height - 96.0) / spanZ);
            zoom = Math.max(0.2, Math.min(8.0, fit));
        }
    }

    @Override
    public void removed() {
        EditorState.setMapPreview(false);
    }

    @Override
    public void renderBackground(DrawContext context) {
        context.fill(0, 0, width, height, MtrTechTheme.BG);
    }

    @Override
    public void render(DrawContext context, int mouseX, int mouseY, float delta) {
        super.render(context, mouseX, mouseY, delta);

        int topY = 28;
        int bottomY = height - 22;
        int centerScreenX = width / 2;
        int centerScreenZ = (topY + bottomY) / 2;

        double spacing = 16.0 * zoom;
        while (spacing < 12.0) {
            spacing *= 2.0;
        }
        while (spacing > 96.0) {
            spacing /= 2.0;
        }
        double originX = centerScreenX - centerX * zoom;
        double originZ = centerScreenZ - centerZ * zoom;

        double firstX = originX - Math.floor(originX / spacing) * spacing;
        for (double x = firstX; x < width; x += spacing) {
            context.fill((int) x, topY, (int) x + 1, bottomY, 0xFF1F2A36);
        }
        double firstZ = originZ - Math.floor(originZ / spacing) * spacing;
        for (double z = firstZ; z < bottomY; z += spacing) {
            context.fill(0, (int) z, width, (int) z + 1, 0xFF1F2A36);
        }

        int axisX = (int) originX;
        if (axisX >= 0 && axisX < width) {
            context.fill(axisX, topY, axisX + 1, bottomY, 0x9938BDF8);
        }
        int axisZ = (int) originZ;
        if (axisZ >= topY && axisZ < bottomY) {
            context.fill(0, axisZ, width, axisZ + 1, 0x99F59E0B);
        }

        // 中心标记
        context.fill(centerScreenX - 4, centerScreenZ, centerScreenX + 5, centerScreenZ + 1, MtrTechTheme.ACCENT);
        context.fill(centerScreenX, centerScreenZ - 4, centerScreenX + 1, centerScreenZ + 5, MtrTechTheme.ACCENT);

        context.enableScissor(0, topY, width, bottomY);
        drawDraft(context, originX, originZ, topY, bottomY);
        context.disableScissor();

        // 顶部栏
        context.fill(0, 0, width, topY, MtrTechTheme.BG);
        context.fill(0, topY - 1, width, topY, MtrTechTheme.BORDER);
        context.drawTextWithShadow(textRenderer, title, 8, 7, MtrTechTheme.TEXT_PRIMARY);
        Text draftInfo = Text.translatable("map.mtr_catenary_tool.draft",
                EditorState.getSegmentCount(), EditorState.supportCount());
        if (textRenderer.getWidth(draftInfo) + 16 < width) {
            context.drawTextWithShadow(textRenderer, draftInfo, 8, 17, MtrTechTheme.TEXT_SECONDARY);
        }
        Text coords = Text.translatable("map.mtr_catenary_tool.coords",
                String.format(Locale.ROOT, "%.0f", centerX),
                String.format(Locale.ROOT, "%.0f", centerZ),
                String.format(Locale.ROOT, "%.2f", zoom));
        int coordsWidth = textRenderer.getWidth(coords);
        if (coordsWidth + 16 < width) {
            context.drawTextWithShadow(textRenderer, coords, width - coordsWidth - 8, 9, MtrTechTheme.TEXT_SECONDARY);
        }

        // 底部栏
        context.fill(0, bottomY, width, height, MtrTechTheme.BG);
        context.fill(0, bottomY, width, bottomY + 1, MtrTechTheme.BORDER);
        context.drawTextWithShadow(textRenderer, Text.translatable("map.mtr_catenary_tool.hint"),
                8, bottomY + 7, MtrTechTheme.TEXT_SECONDARY);
    }

    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        if (keyCode == GLFW.GLFW_KEY_EQUAL || keyCode == GLFW.GLFW_KEY_KP_ADD) {
            zoom = Math.min(8.0, zoom * 1.2);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_MINUS || keyCode == GLFW.GLFW_KEY_KP_SUBTRACT) {
            zoom = Math.max(0.2, zoom / 1.2);
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_LEFT) {
            centerX -= 24.0 / zoom;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_RIGHT) {
            centerX += 24.0 / zoom;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_UP) {
            centerZ -= 24.0 / zoom;
            return true;
        }
        if (keyCode == GLFW.GLFW_KEY_DOWN) {
            centerZ += 24.0 / zoom;
            return true;
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            dragging = true;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (button == GLFW.GLFW_MOUSE_BUTTON_LEFT) {
            dragging = false;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double deltaX, double deltaY) {
        if (dragging) {
            centerX -= (mouseX - lastMouseX) / zoom;
            centerZ -= (mouseY - lastMouseY) / zoom;
            lastMouseX = mouseX;
            lastMouseY = mouseY;
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, deltaX, deltaY);
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double amount) {
        zoom = Math.max(0.2, Math.min(8.0, zoom * (amount > 0 ? 1.15 : 1.0 / 1.15)));
        return true;
    }

    @Override
    public boolean shouldPause() {
        return false;
    }

    private void drawDraft(DrawContext context, double originX, double originZ, int topY, int bottomY) {
        CatenaryConfig config = CatenaryConfig.get();
        CatenaryConfig.Preview preview = config.preview;
        int roadbedColor = MtrTechTheme.parseHex(preview.roadbedColor, MtrTechTheme.ACCENT);
        int highlightColor = MtrTechTheme.parseHex(preview.highlightColor, MtrTechTheme.ACCENT);
        int errorColor = MtrTechTheme.parseHex(preview.errorSegmentColor, MtrTechTheme.ERROR);
        int warningColor = MtrTechTheme.parseHex(preview.warningColor, MtrTechTheme.WARNING);
        int contactColor = MtrTechTheme.parseHex(preview.catenaryColor, MtrTechTheme.SUCCESS);
        int messengerColor = MtrTechTheme.parseHex(preview.messengerColor, MtrTechTheme.WARNING);
        int thickness = Math.max(1, (int) Math.round(preview.lineWidth));

        List<EditorState.DraftSegment> segments = EditorState.getSegments();
        if (config.sampling.showCenterLine) {
            for (EditorState.DraftSegment segment : segments) {
                if (segment.nodes.isEmpty()) {
                    continue;
                }
                boolean selected = EditorState.isSelected(segment.id);
                boolean valid = EditorState.isSegmentValid(segment);
                int color = preview.conflictHighlight && !valid ? errorColor : selected ? highlightColor : roadbedColor;
                int lineWidth = selected ? thickness + 1 : thickness;
                for (int i = 1; i < segment.nodes.size(); i++) {
                    EditorState.DraftNode a = segment.nodes.get(i - 1);
                    EditorState.DraftNode b = segment.nodes.get(i);
                    drawMapLine(context,
                            (int) Math.round(originX + a.x * zoom), (int) Math.round(originZ + a.z * zoom),
                            (int) Math.round(originX + b.x * zoom), (int) Math.round(originZ + b.z * zoom),
                            color, lineWidth, topY, bottomY);
                }
                for (EditorState.DraftNode node : segment.nodes) {
                    int nx = (int) Math.round(originX + node.x * zoom);
                    int nz = (int) Math.round(originZ + node.z * zoom);
                    if (nz < topY || nz > bottomY) {
                        continue;
                    }
                    context.fill(nx - 2, nz - 2, nx + 3, nz + 3, selected ? highlightColor : color);
                }
            }
        }

        for (EditorState.DraftSegment segment : segments) {
            List<EditorState.Support> supports = EditorState.layoutSupports(segment);
            if (supports.isEmpty()) {
                continue;
            }
            if (preview.showConnectionHint) {
                for (int i = 1; i < supports.size(); i++) {
                    EditorState.Support a = supports.get(i - 1);
                    EditorState.Support b = supports.get(i);
                    int ax = (int) Math.round(originX + a.anchorX * zoom);
                    int az = (int) Math.round(originZ + a.anchorZ * zoom);
                    int bx = (int) Math.round(originX + b.anchorX * zoom);
                    int bz = (int) Math.round(originZ + b.anchorZ * zoom);
                    drawMapLine(context, ax, az, bx, bz, contactColor, 1, topY, bottomY);
                    drawMapLine(context, ax, az - 2, bx, bz - 2, MtrTechTheme.withOpacity(messengerColor, 0.7), 1, topY, bottomY);
                }
            }
            for (EditorState.Support support : supports) {
                int px = (int) Math.round(originX + support.poleX * zoom);
                int pz = (int) Math.round(originZ + support.poleZ * zoom);
                if (pz < topY || pz > bottomY) {
                    continue;
                }
                int color = support.locked ? warningColor : contactColor;
                context.fill(px - 3, pz - 3, px + 4, pz + 4, 0xCC0D1218);
                context.drawBorder(px - 3, pz - 3, 7, 7, color);
                context.fill(px - 1, pz - 1, px + 2, pz + 2, color);
                if (preview.showAnchorSphere && support.kind != null && !"pole".equals(support.kind)) {
                    int ax = (int) Math.round(originX + support.anchorX * zoom);
                    int az = (int) Math.round(originZ + support.anchorZ * zoom);
                    if (az >= topY && az <= bottomY) {
                        context.fill(ax - 2, az - 2, ax + 3, az + 3, color);
                    }
                }
            }
        }
    }

    private void drawMapLine(DrawContext context, int x1, int y1, int x2, int y2, int color,
                             int thickness, int topY, int bottomY) {
        int dx = Math.abs(x2 - x1);
        int dy = Math.abs(y2 - y1);
        int steps = Math.max(dx, dy);
        int half = Math.max(0, thickness / 2);
        if (steps == 0) {
            if (y1 >= topY && y1 <= bottomY) {
                context.fill(x1 - half, y1 - half, x1 + half + 1, y1 + half + 1, color);
            }
            return;
        }
        int step = Math.max(1, steps / 400);
        for (int i = 0; i <= steps; i += step) {
            int px = x1 + (x2 - x1) * i / steps;
            int py = y1 + (y2 - y1) * i / steps;
            if (py < topY || py > bottomY) {
                continue;
            }
            context.fill(px - half, py - half, px + half + 1, py + half + 1, color);
        }
    }
}
