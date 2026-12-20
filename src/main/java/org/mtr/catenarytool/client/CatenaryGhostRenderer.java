package org.mtr.catenarytool.client;

import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderContext;
import net.fabricmc.fabric.api.client.rendering.v1.WorldRenderEvents;
import net.minecraft.block.BlockState;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.render.LightmapTextureManager;
import net.minecraft.client.render.OverlayTexture;
import net.minecraft.client.render.RenderLayer;
import net.minecraft.client.render.VertexConsumer;
import net.minecraft.client.render.VertexConsumerProvider;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.util.math.MatrixStack;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.Vec3i;
import net.minecraft.util.math.random.Random;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.generation.PlacementSpec;
import org.mtr.catenarytool.generation.PlacementStates;
import org.mtr.catenarytool.theme.MtrTechTheme;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 3D ghost 预览：在已进入编辑模式时以半透明模型显示待放置的 MSD 支撑与节点，并绘制接触线/承力索。
 */
public final class CatenaryGhostRenderer {

    private CatenaryGhostRenderer() {
    }

    public static void register() {
        WorldRenderEvents.AFTER_TRANSLUCENT.register(CatenaryGhostRenderer::render);
    }

    private static void render(WorldRenderContext context) {
        MinecraftClient client = MinecraftClient.getInstance();
        if (!EditorState.isActive() || client.player == null || client.world == null) {
            return;
        }
        List<PlacementSpec> plan = ClientGeneration.previewPlan();
        if (plan.isEmpty()) {
            return;
        }
        VertexConsumerProvider consumers = context.consumers();
        if (consumers == null) {
            return;
        }
        CatenaryConfig config = CatenaryConfig.get();
        CatenaryConfig.Preview preview = config.preview;
        int poleColor = MtrTechTheme.parseHex(preview.roadbedColor, MtrTechTheme.ACCENT);
        int armColor = MtrTechTheme.parseHex(preview.catenaryColor, MtrTechTheme.SUCCESS);
        int nodeColor = MtrTechTheme.parseHex(preview.messengerColor, MtrTechTheme.WARNING);
        float alpha = (float) Math.max(0.1, Math.min(1.0, preview.ghostOpacity));
        Vec3d cameraPos = context.camera().getPos();
        double maxDistance = Math.max(64.0, preview.shadowHeightOffset * 6.0);
        double maxDistanceSq = maxDistance * maxDistance;
        MatrixStack matrices = context.matrixStack();
        VertexConsumer lines = consumers.getBuffer(RenderLayer.getLines());
        VertexConsumer ghostBlocks = consumers.getBuffer(RenderLayer.getTranslucent());
        Random random = Random.create(0);

        Map<Long, List<PlacementSpec>> nodesBySegment = new LinkedHashMap<>();
        for (PlacementSpec placement : plan) {
            double rx = placement.x + 0.5 - cameraPos.x;
            double ry = placement.y + 0.5 - cameraPos.y;
            double rz = placement.z + 0.5 - cameraPos.z;
            if (rx * rx + ry * ry + rz * rz > maxDistanceSq) {
                continue;
            }
            boolean isNode = "node".equals(placement.partId);
            if (isNode) {
                nodesBySegment.computeIfAbsent(placement.segmentId, key -> new ArrayList<>()).add(placement);
                if (!preview.showAnchorSphere) {
                    continue;
                }
            }
            BlockState state = PlacementStates.resolve(placement.blockId, placement.yaw);
            if (state != null) {
                matrices.push();
                matrices.translate(placement.x - cameraPos.x, placement.y - cameraPos.y, placement.z - cameraPos.z);
                renderGhostModel(client, state, matrices, ghostBlocks, random, alpha);
                matrices.pop();
                if (!isNode) {
                    continue;
                }
            }
            int color = "pole".equals(placement.partId) ? poleColor
                    : isNode ? nodeColor : armColor;
            float r = channel(color, 16);
            float g = channel(color, 8);
            float b = channel(color, 0);
            matrices.push();
            matrices.translate(placement.x - cameraPos.x, placement.y - cameraPos.y, placement.z - cameraPos.z);
            Matrix4f matrix = matrices.peek().getPositionMatrix();
            if (isNode) {
                drawCross(lines, matrix, 0.5f, 0.5f, 0.5f, 0.28f, r, g, b, alpha);
            } else {
                drawBox(lines, matrix, 0.0f, 0.0f, 0.0f, 1.0f, r, g, b, alpha);
            }
            matrices.pop();
        }

        int contactColor = MtrTechTheme.parseHex(preview.catenaryColor, MtrTechTheme.SUCCESS);
        int messengerColor = MtrTechTheme.parseHex(preview.messengerColor, MtrTechTheme.WARNING);
        float cr = channel(contactColor, 16);
        float cg = channel(contactColor, 8);
        float cb = channel(contactColor, 0);
        float mr = channel(messengerColor, 16);
        float mg = channel(messengerColor, 8);
        float mb = channel(messengerColor, 0);
        double dropperSpacing = Math.max(0.5, config.profile.dropperSpacing);
        if (preview.showConnectionHint) {
            for (List<PlacementSpec> nodes : nodesBySegment.values()) {
                nodes.sort(Comparator.comparingInt((PlacementSpec spec) -> spec.supportIndex)
                        .thenComparingInt(spec -> spec.x));
                for (int i = 1; i < nodes.size(); i++) {
                    PlacementSpec a = nodes.get(i - 1);
                    PlacementSpec b = nodes.get(i);
                    double ax = a.x + 0.5 - cameraPos.x;
                    double ay = a.y + 0.5 - cameraPos.y;
                    double az = a.z + 0.5 - cameraPos.z;
                    double bx = b.x + 0.5 - cameraPos.x;
                    double by = b.y + 0.5 - cameraPos.y;
                    double bz = b.z + 0.5 - cameraPos.z;
                    if (ax * ax + ay * ay + az * az > maxDistanceSq && bx * bx + by * by + bz * bz > maxDistanceSq) {
                        continue;
                    }
                    line(lines, identity(), (float) ax, (float) ay, (float) az,
                            (float) bx, (float) by, (float) bz, cr, cg, cb, alpha);
                    line(lines, identity(), (float) ax, (float) (ay + 1.2), (float) az,
                            (float) bx, (float) (by + 1.2), (float) bz, mr, mg, mb, alpha * 0.8f);
                    double horizontal = Math.hypot(bx - ax, bz - az);
                    int droppers = Math.max(0, (int) Math.floor(horizontal / dropperSpacing) - 1);
                    for (int d = 1; d <= droppers; d++) {
                        double t = d / (double) (droppers + 1);
                        float dx = (float) (ax + (bx - ax) * t);
                        float dy = (float) (ay + (by - ay) * t);
                        float dz = (float) (az + (bz - az) * t);
                        line(lines, identity(), dx, dy, dz, dx, dy + 1.2f, dz, cr, cg, cb, alpha * 0.65f);
                    }
                }
            }
        }
        if (consumers instanceof VertexConsumerProvider.Immediate immediate) {
            immediate.draw(RenderLayer.getTranslucent());
            immediate.draw(RenderLayer.getLines());
        }
    }

    private static void renderGhostModel(MinecraftClient client, BlockState state, MatrixStack matrices,
                                         VertexConsumer consumer, Random random, float alpha) {
        BakedModel model = client.getBlockRenderManager().getModel(state);
        if (model == null) {
            return;
        }
        MatrixStack.Entry entry = matrices.peek();
        for (Direction direction : Direction.values()) {
            emitQuads(model.getQuads(state, direction, random), entry, consumer, alpha);
        }
        emitQuads(model.getQuads(state, null, random), entry, consumer, alpha);
    }

    private static void emitQuads(List<BakedQuad> quads, MatrixStack.Entry entry, VertexConsumer consumer, float alpha) {
        Matrix4f positionMatrix = entry.getPositionMatrix();
        Matrix3f normalMatrix = entry.getNormalMatrix();
        for (BakedQuad quad : quads) {
            int[] data = quad.getVertexData();
            int vertexCount = data.length / 8;
            Vec3i vector = quad.getFace().getVector();
            Vector3f normal = normalMatrix.transform(new Vector3f(vector.getX(), vector.getY(), vector.getZ()));
            for (int i = 0; i < vertexCount; i++) {
                int base = i * 8;
                float x = Float.intBitsToFloat(data[base]);
                float y = Float.intBitsToFloat(data[base + 1]);
                float z = Float.intBitsToFloat(data[base + 2]);
                float u = Float.intBitsToFloat(data[base + 4]);
                float v = Float.intBitsToFloat(data[base + 5]);
                consumer.vertex(positionMatrix, x, y, z)
                        .color(1.0f, 1.0f, 1.0f, alpha)
                        .texture(u, v)
                        .overlay(OverlayTexture.DEFAULT_UV)
                        .light(LightmapTextureManager.MAX_LIGHT_COORDINATE)
                        .normal(normalMatrix, normal.x, normal.y, normal.z)
                        .next();
            }
        }
    }

    private static float channel(int argb, int shift) {
        return ((argb >> shift) & 0xFF) / 255.0f;
    }

    private static Matrix4f identity() {
        return new Matrix4f();
    }

    private static void drawBox(VertexConsumer lines, Matrix4f matrix, float x, float y, float z, float size,
                                float r, float g, float b, float a) {
        float x2 = x + size;
        float y2 = y + size;
        float z2 = z + size;
        line(lines, matrix, x, y, z, x2, y, z, r, g, b, a);
        line(lines, matrix, x2, y, z, x2, y, z2, r, g, b, a);
        line(lines, matrix, x2, y, z2, x, y, z2, r, g, b, a);
        line(lines, matrix, x, y, z2, x, y, z, r, g, b, a);
        line(lines, matrix, x, y2, z, x2, y2, z, r, g, b, a);
        line(lines, matrix, x2, y2, z, x2, y2, z2, r, g, b, a);
        line(lines, matrix, x2, y2, z2, x, y2, z2, r, g, b, a);
        line(lines, matrix, x, y2, z2, x, y2, z, r, g, b, a);
        line(lines, matrix, x, y, z, x, y2, z, r, g, b, a);
        line(lines, matrix, x2, y, z, x2, y2, z, r, g, b, a);
        line(lines, matrix, x2, y, z2, x2, y2, z2, r, g, b, a);
        line(lines, matrix, x, y, z2, x, y2, z2, r, g, b, a);
    }

    private static void drawCross(VertexConsumer lines, Matrix4f matrix, float x, float y, float z, float size,
                                  float r, float g, float b, float a) {
        line(lines, matrix, x - size, y, z, x + size, y, z, r, g, b, a);
        line(lines, matrix, x, y - size, z, x, y + size, z, r, g, b, a);
        line(lines, matrix, x, y, z - size, x, y, z + size, r, g, b, a);
    }

    private static void line(VertexConsumer lines, Matrix4f matrix,
                             float x1, float y1, float z1, float x2, float y2, float z2,
                             float r, float g, float b, float a) {
        float dx = x2 - x1;
        float dy = y2 - y1;
        float dz = z2 - z1;
        float len = (float) Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (len < 1e-5f) {
            return;
        }
        float nx = dx / len;
        float ny = dy / len;
        float nz = dz / len;
        lines.vertex(matrix, x1, y1, z1).color(r, g, b, a).normal(nx, ny, nz).next();
        lines.vertex(matrix, x2, y2, z2).color(r, g, b, a).normal(nx, ny, nz).next();
    }
}
