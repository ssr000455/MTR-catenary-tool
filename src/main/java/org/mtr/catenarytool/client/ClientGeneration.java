package org.mtr.catenarytool.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.minecraft.client.MinecraftClient;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.text.Text;
import org.mtr.catenarytool.config.CatenaryConfig;
import org.mtr.catenarytool.generation.GenerationPlanner;
import org.mtr.catenarytool.generation.GenerationRequest;
import org.mtr.catenarytool.generation.GenerationService;
import org.mtr.catenarytool.generation.GenerationStatus;
import org.mtr.catenarytool.generation.PlacementSpec;

import java.util.ArrayList;
import java.util.List;

/**
 * 客户端生成请求、状态接收与 2D/3D 预览缓存。
 */
public final class ClientGeneration {

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static long cachedSignature = Long.MIN_VALUE;
    private static List<PlacementSpec> cachedPreview = List.of();
    private static GenerationStatus lastStatus;

    private ClientGeneration() {
    }

    public static void registerClient() {
        ClientPlayNetworking.registerGlobalReceiver(GenerationService.CHANNEL_STATUS,
                (client, handler, buf, responseSender) -> {
                    String json = buf.readString(32767);
                    client.execute(() -> handleStatus(json));
                });
    }

    public static GenerationRequest buildRequest(boolean selectedOnly, String mode) {
        CatenaryConfig config = CatenaryConfig.get();
        GenerationRequest request = new GenerationRequest();
        request.mode = mode == null ? "all" : mode;
        request.selectedOnly = selectedOnly;
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null && client.world != null) {
            request.dimension = client.world.getRegistryKey().getValue().toString();
        }
        CatenaryConfig.Profile profile = config.profile;
        request.profile.template = profile.template;
        request.profile.mastSpacing = profile.mastSpacing;
        request.profile.supportHeight = profile.supportHeight;
        request.profile.stagger = profile.stagger;
        request.profile.poleOffset = profile.poleOffset;
        request.profile.dropperSpacing = profile.dropperSpacing;
        request.profile.anchorRopeLength = profile.anchorRopeLength;
        request.profile.sectionLength = profile.sectionLength;
        request.profile.designSpeed = profile.designSpeed;
        request.profile.tension = profile.tension;
        request.profile.snapAngle = profile.snapAngle;
        request.profile.curveAutoDensify = profile.curveAutoDensify;
        request.profile.curveMinRadius = profile.curveMinRadius;
        if (config.msdMapping != null && config.msdMapping.parts != null) {
            for (CatenaryConfig.MsdPart part : config.msdMapping.parts) {
                if (part == null || part.id == null) {
                    continue;
                }
                GenerationRequest.PartSpec spec = new GenerationRequest.PartSpec();
                spec.id = part.id;
                if (part.blockIds != null) {
                    spec.blockIds = new ArrayList<>(part.blockIds);
                }
                spec.yawOffset = part.yawOffset;
                spec.pitchOffset = part.pitchOffset;
                spec.rollOffset = part.rollOffset;
                spec.anchorX = part.anchorX;
                spec.anchorY = part.anchorY;
                spec.anchorZ = part.anchorZ;
                spec.minHeight = part.minHeight;
                spec.maxHeight = part.maxHeight;
                spec.minSideOffset = part.minSideOffset;
                spec.maxSideOffset = part.maxSideOffset;
                spec.calibrated = part.calibrated;
                request.parts.put(spec.id, spec);
            }
        }
        List<EditorState.DraftSegment> segments = selectedOnly
                ? EditorState.getSelectedSegments() : EditorState.getSegments();
        for (EditorState.DraftSegment segment : segments) {
            GenerationRequest.SegmentSpec spec = new GenerationRequest.SegmentSpec();
            spec.id = segment.id;
            spec.name = segment.name;
            spec.styleId = segment.styleId;
            spec.preset = segment.preset;
            spec.forcedForm = segment.forcedForm;
            spec.connectorsCustomized = segment.connectorsCustomized;
            String segmentStyle = segment.styleId != null && !segment.styleId.isEmpty()
                    ? segment.styleId : segment.preset;
            if (segmentStyle == null || segmentStyle.isEmpty()) {
                segmentStyle = EditorState.getStyleId();
            }
            spec.styleTemplate = EditorState.styleTemplateOf(segmentStyle);
            if (segmentStyle.startsWith("style_")) {
                for (CatenaryConfig.MsdPart part : EditorState.styleParts(segmentStyle)) {
                    GenerationRequest.PartSpec partSpec = toPartSpec(part);
                    if (partSpec.id != null) {
                        spec.parts.put(partSpec.id, partSpec);
                    }
                }
            }
            if (segment.connectors != null) {
                for (EditorState.DraftConnector connector : segment.connectors) {
                    if (connector == null) {
                        continue;
                    }
                    GenerationRequest.ConnectorSpec connectorSpec = new GenerationRequest.ConnectorSpec();
                    connectorSpec.x = connector.x;
                    connectorSpec.y = connector.y;
                    connectorSpec.z = connector.z;
                    connectorSpec.yaw = connector.yaw;
                    spec.connectors.add(connectorSpec);
                }
            }
            for (EditorState.DraftNode node : segment.nodes) {
                GenerationRequest.NodeSpec nodeSpec = new GenerationRequest.NodeSpec();
                nodeSpec.x = node.x;
                nodeSpec.y = node.y;
                nodeSpec.z = node.z;
                nodeSpec.yaw = node.yaw;
                nodeSpec.pitch = node.pitch;
                spec.nodes.add(nodeSpec);
            }
            if (segment.supportOverrides != null) {
                for (EditorState.DraftSupportOverride override : segment.supportOverrides) {
                    if (override == null) {
                        continue;
                    }
                    GenerationRequest.OverrideSpec overrideSpec = new GenerationRequest.OverrideSpec();
                    overrideSpec.index = override.index;
                    overrideSpec.offsetX = override.offsetX;
                    overrideSpec.offsetY = override.offsetY;
                    overrideSpec.offsetZ = override.offsetZ;
                    overrideSpec.yawOffset = override.yawOffset;
                    overrideSpec.locked = override.locked;
                    spec.overrides.add(overrideSpec);
                }
            }
            request.segments.add(spec);
        }
        return request;
    }

    private static GenerationRequest.PartSpec toPartSpec(CatenaryConfig.MsdPart part) {
        GenerationRequest.PartSpec spec = new GenerationRequest.PartSpec();
        spec.id = part.id;
        if (part.blockIds != null) {
            spec.blockIds = new ArrayList<>(part.blockIds);
        }
        spec.yawOffset = part.yawOffset;
        spec.pitchOffset = part.pitchOffset;
        spec.rollOffset = part.rollOffset;
        spec.anchorX = part.anchorX;
        spec.anchorY = part.anchorY;
        spec.anchorZ = part.anchorZ;
        spec.minHeight = part.minHeight;
        spec.maxHeight = part.maxHeight;
        spec.minSideOffset = part.minSideOffset;
        spec.maxSideOffset = part.maxSideOffset;
        spec.calibrated = part.calibrated;
        return spec;
    }

    public static List<PlacementSpec> previewPlan() {
        long signature = previewSignature();
        if (signature != cachedSignature) {
            cachedSignature = signature;
            MinecraftClient client = MinecraftClient.getInstance();
            cachedPreview = GenerationPlanner.build(buildRequest(false, "all"), client == null ? null : client.world);
        }
        return cachedPreview;
    }

    private static long previewSignature() {
        CatenaryConfig config = CatenaryConfig.get();
        long hash = EditorState.getRevision() * 31L;
        CatenaryConfig.Profile p = config.profile;
        hash = hash * 31L + Double.hashCode(p.mastSpacing);
        hash = hash * 31L + Double.hashCode(p.supportHeight);
        hash = hash * 31L + Double.hashCode(p.stagger);
        hash = hash * 31L + Double.hashCode(p.poleOffset);
        hash = hash * 31L + Double.hashCode(p.curveMinRadius);
        hash = hash * 31L + Double.hashCode(p.anchorRopeLength);
        hash = hash * 31L + Double.hashCode(p.sectionLength);
        hash = hash * 31L + Double.hashCode(p.dropperSpacing);
        hash = hash * 31L + (p.curveAutoDensify ? 1 : 0);
        hash = hash * 31L + p.snapAngle;
        hash = hash * 31L + p.template.hashCode();
        if (config.msdMapping != null && config.msdMapping.parts != null) {
            for (CatenaryConfig.MsdPart part : config.msdMapping.parts) {
                if (part == null) {
                    continue;
                }
                hash = hash * 31L + (part.id == null ? 0 : part.id.hashCode());
                hash = hash * 31L + (part.blockIds == null ? 0 : part.blockIds.hashCode());
                hash = hash * 31L + Double.hashCode(part.minHeight);
                hash = hash * 31L + Double.hashCode(part.maxHeight);
                hash = hash * 31L + Double.hashCode(part.minSideOffset);
                hash = hash * 31L + Double.hashCode(part.maxSideOffset);
                hash = hash * 31L + Double.hashCode(part.yawOffset);
                hash = hash * 31L + Double.hashCode(part.anchorX);
                hash = hash * 31L + Double.hashCode(part.anchorY);
                hash = hash * 31L + Double.hashCode(part.anchorZ);
            }
        }
        return hash;
    }

    public static void sendRequest(GenerationRequest request) {
        if (request == null) {
            return;
        }
        String json = GSON.toJson(request);
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeString(json);
        ClientPlayNetworking.send(GenerationService.CHANNEL_GENERATE, buf);
        EditorState.setStatusMessage(Text.translatable("message.mtr_catenary_tool.generate_sent").getString());
    }

    public static void sendRollback(long batchId) {
        PacketByteBuf buf = PacketByteBufs.create();
        buf.writeLong(batchId);
        ClientPlayNetworking.send(GenerationService.CHANNEL_ROLLBACK, buf);
        EditorState.setStatusMessage(Text.translatable("message.mtr_catenary_tool.rollback_sent").getString());
    }

    public static void sendCancel() {
        ClientPlayNetworking.send(GenerationService.CHANNEL_CANCEL, PacketByteBufs.empty());
        EditorState.setStatusMessage(Text.translatable("message.mtr_catenary_tool.cancel_sent").getString());
    }

    public static GenerationStatus lastStatus() {
        return lastStatus;
    }

    private static void handleStatus(String json) {
        GenerationStatus status;
        try {
            status = GSON.fromJson(json, GenerationStatus.class);
        } catch (Exception e) {
            return;
        }
        if (status == null) {
            return;
        }
        String message = status.message;
        if (status.messageKey != null && !status.messageKey.isEmpty()) {
            Object[] args = status.messageArgs == null ? new Object[0] : status.messageArgs.toArray();
            message = Text.translatable(status.messageKey, args).getString();
        }
        if (message == null || message.isEmpty()) {
            return;
        }
        status.message = message;
        lastStatus = status;
        EditorState.setStatusMessage(status.message);
        MinecraftClient client = MinecraftClient.getInstance();
        if (client != null && client.player != null && status.done) {
            client.inGameHud.setOverlayMessage(Text.literal(status.message), false);
        }
    }
}
