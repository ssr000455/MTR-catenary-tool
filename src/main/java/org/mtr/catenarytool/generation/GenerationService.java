package org.mtr.catenarytool.generation;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.brigadier.arguments.LongArgumentType;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PacketByteBufs;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.StringNbtReader;
import net.minecraft.network.PacketByteBuf;
import net.minecraft.registry.Registries;
import net.minecraft.registry.RegistryKey;
import net.minecraft.registry.RegistryKeys;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Property;
import net.minecraft.text.Text;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import org.mtr.catenarytool.MtrCatenaryTool;
import org.mtr.catenarytool.config.CatenaryConfig;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * 服务端施工与回滚服务：按批次分批落地方块，记录原方块并可整体回滚，批次记录持久化到配置目录。
 */
public final class GenerationService {

    public static final Identifier CHANNEL_GENERATE = new Identifier(MtrCatenaryTool.MOD_ID, "generate");
    public static final Identifier CHANNEL_ROLLBACK = new Identifier(MtrCatenaryTool.MOD_ID, "rollback");
    public static final Identifier CHANNEL_CANCEL = new Identifier(MtrCatenaryTool.MOD_ID, "cancel");
    public static final Identifier CHANNEL_STATUS = new Identifier(MtrCatenaryTool.MOD_ID, "status");

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    private static final int BLOCKS_PER_TICK = 64;
    private static final int MAX_PLAN_SIZE = 50000;
    private static final int MAX_HISTORY = 30;

    private static final Deque<Job> queue = new ArrayDeque<>();
    private static Job current;
    private static final List<BatchRecord> history = new ArrayList<>();
    private static long nextBatchId = 1L;
    private static boolean loaded = false;

    private GenerationService() {
    }

    public static void registerServer() {
        ServerTickEvents.END_SERVER_TICK.register(GenerationService::tick);
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) ->
                dispatcher.register(CommandManager.literal("mtrcatenary")
                        .requires(source -> source.getServer().isSingleplayer() || source.hasPermissionLevel(2))
                        .then(CommandManager.literal("rollback")
                                .executes(context -> {
                                    submitRollbackFromCommand(context.getSource(), -1L);
                                    return 1;
                                })
                                .then(CommandManager.argument("id", LongArgumentType.longArg(1L))
                                        .executes(context -> {
                                            submitRollbackFromCommand(context.getSource(),
                                                    LongArgumentType.getLong(context, "id"));
                                            return 1;
                                        })))
                        .then(CommandManager.literal("batches").executes(context -> {
                            listBatches(context.getSource());
                            return 1;
                        }))
                        .then(CommandManager.literal("cancel").executes(context -> {
                            ServerPlayerEntity player = context.getSource().getPlayer();
                            cancelJobs(player == null ? null : player.getUuid());
                            context.getSource().sendFeedback(() -> Text.translatable("message.mtr_catenary_tool.cancel_done"), false);
                            return 1;
                        }))));

        ServerPlayNetworking.registerGlobalReceiver(CHANNEL_GENERATE,
                (server, player, handler, buf, responseSender) -> {
                    String json = buf.readString(32767);
                    server.execute(() -> handleGenerate(player, json));
                });
        ServerPlayNetworking.registerGlobalReceiver(CHANNEL_ROLLBACK,
                (server, player, handler, buf, responseSender) -> {
                    long batchId = buf.readLong();
                    server.execute(() -> submitRollback(player, batchId));
                });
        ServerPlayNetworking.registerGlobalReceiver(CHANNEL_CANCEL,
                (server, player, handler, buf, responseSender) ->
                        server.execute(() -> cancelJobs(player.getUuid())));
    }

    private static void handleGenerate(ServerPlayerEntity player, String json) {
        if (!canModify(player)) {
            sendStatus(player, failure("place", "message.mtr_catenary_tool.no_permission"));
            return;
        }
        GenerationRequest request;
        try {
            request = GSON.fromJson(json, GenerationRequest.class);
        } catch (Exception e) {
            sendStatus(player, failure("place", "message.mtr_catenary_tool.parse_failed"));
            return;
        }
        if (request == null || request.segments == null || request.segments.isEmpty()) {
            sendStatus(player, failure("place", "message.mtr_catenary_tool.draft_empty"));
            return;
        }
        ServerWorld world = resolveWorld(player.getServer(), request.dimension);
        if (world == null) {
            sendStatus(player, failure("place", "message.mtr_catenary_tool.dimension_missing", request.dimension));
            return;
        }
        List<PlacementSpec> placements = GenerationPlanner.build(request, world);
        if (placements.isEmpty()) {
            sendStatus(player, failure("place", "message.mtr_catenary_tool.plan_empty"));
            return;
        }
        if (placements.size() > MAX_PLAN_SIZE) {
            sendStatus(player, failure("place", "message.mtr_catenary_tool.plan_too_large", placements.size()));
            return;
        }
        Job job = new Job("place", request.dimension, player.getUuid(), player.getName().getString(), placements, null);
        job.mode = request.mode;
        job.chunkBatches = groupByChunk(placements);
        queue.addLast(job);
        GenerationStatus status = new GenerationStatus();
        status.type = "place";
        status.progress = true;
        setMessage(status, "message.mtr_catenary_tool.queued_place", placements.size(), job.chunkBatches.size());
        status.total = placements.size();
        sendStatus(player, status);
    }

    public static void submitRollback(ServerPlayerEntity player, long batchId) {
        if (!canModify(player)) {
            sendStatus(player, failure("rollback", "message.mtr_catenary_tool.no_permission"));
            return;
        }
        ensureLoaded();
        BatchRecord target = findBatch(batchId);
        if (target == null) {
            sendStatus(player, failure("rollback", "message.mtr_catenary_tool.no_rollback_batch"));
            return;
        }
        if ("rolled_back".equals(target.status)) {
            sendStatus(player, failure("rollback", "message.mtr_catenary_tool.batch_already_rolled_back", target.id));
            return;
        }
        if (target.changes == null || target.changes.isEmpty()) {
            sendStatus(player, failure("rollback", "message.mtr_catenary_tool.batch_no_blocks", target.id));
            return;
        }
        Job job = new Job("rollback", target.dimension, player.getUuid(), player.getName().getString(),
                null, target);
        job.rollbackIndex = target.changes.size() - 1;
        job.total = target.changes.size();
        queue.addLast(job);
        GenerationStatus status = new GenerationStatus();
        status.type = "rollback";
        status.progress = true;
        status.batchId = target.id;
        status.total = job.total;
        setMessage(status, "message.mtr_catenary_tool.queued_rollback", target.id);
        sendStatus(player, status);
    }

    private static void submitRollbackFromCommand(net.minecraft.server.command.ServerCommandSource source, long batchId) {
        ensureLoaded();
        BatchRecord target = findBatch(batchId);
        if (target == null) {
            source.sendFeedback(() -> Text.translatable("message.mtr_catenary_tool.no_rollback_batch"), false);
            return;
        }
        if ("rolled_back".equals(target.status)) {
            source.sendFeedback(() -> Text.translatable(
                    "message.mtr_catenary_tool.batch_already_rolled_back", target.id), false);
            return;
        }
        Job job = new Job("rollback", target.dimension, null, source.getName(), null, target);
        job.rollbackIndex = target.changes.size() - 1;
        job.total = target.changes.size();
        queue.addLast(job);
        source.sendFeedback(() -> Text.translatable(
                "message.mtr_catenary_tool.queued_rollback", target.id), false);
    }

    private static void listBatches(net.minecraft.server.command.ServerCommandSource source) {
        ensureLoaded();
        if (history.isEmpty()) {
            source.sendFeedback(() -> Text.translatable("message.mtr_catenary_tool.no_batches"), false);
            return;
        }
        List<BatchRecord> sorted = new ArrayList<>(history);
        sorted.sort((a, b) -> Long.compare(b.id, a.id));
        for (int i = 0; i < sorted.size() && i < 10; i++) {
            BatchRecord record = sorted.get(i);
            source.sendFeedback(() -> Text.translatable("message.mtr_catenary_tool.batch_list_line",
                    record.id, record.status, record.placed, record.total, record.skipped, record.player), false);
        }
    }

    public static void cancelJobs(UUID playerId) {
        if (current != null && (playerId == null || playerId.equals(current.playerId))) {
            current.cancelled = true;
        }
        if (playerId == null) {
            queue.clear();
        } else {
            queue.removeIf(job -> playerId.equals(job.playerId));
        }
    }

    private static boolean canModify(ServerPlayerEntity player) {
        if (player == null) {
            return false;
        }
        MinecraftServer server = player.getServer();
        return server != null && (server.isSingleplayer() || player.hasPermissionLevel(2));
    }

    private static void tick(MinecraftServer server) {
        ensureLoaded();
        if (current == null) {
            current = queue.pollFirst();
            if (current == null) {
                return;
            }
        }
        ServerWorld world = resolveWorld(server, current.dimension);
        if (world == null) {
            failJob(server, current, "message.mtr_catenary_tool.dimension_missing", current.dimension);
            current = null;
            return;
        }
        if (current.cancelled) {
            finishJob(server, current);
            current = null;
            return;
        }
        if ("place".equals(current.type)) {
            tickPlace(server, world, current);
        } else {
            tickRollback(server, world, current);
        }
        if (current != null && (current.finished || current.cancelled)) {
            finishJob(server, current);
            current = null;
        }
    }

    private static List<List<PlacementSpec>> groupByChunk(List<PlacementSpec> placements) {
        Map<Long, List<PlacementSpec>> grouped = new LinkedHashMap<>();
        for (PlacementSpec placement : placements) {
            long key = ((long) (placement.x >> 4) << 32) ^ (placement.z >> 4 & 0xFFFFFFFFL);
            grouped.computeIfAbsent(key, k -> new ArrayList<>()).add(placement);
        }
        return new ArrayList<>(grouped.values());
    }

    private static void tickPlace(MinecraftServer server, ServerWorld world, Job job) {
        if (job.chunkBatches == null) {
            job.chunkBatches = groupByChunk(job.placements);
        }
        CatenaryConfig config = CatenaryConfig.get();
        int remaining = BLOCKS_PER_TICK;
        while (remaining > 0 && job.batchIndex < job.chunkBatches.size()) {
            List<PlacementSpec> batch = job.chunkBatches.get(job.batchIndex);
            int batchRemaining = batch.size() - job.batchOffset;
            if (batchRemaining <= 0) {
                job.batchIndex++;
                job.batchOffset = 0;
                continue;
            }
            if (batchRemaining > remaining && remaining < BLOCKS_PER_TICK) {
                break;
            }
            int toProcess = Math.min(remaining, batchRemaining);
            for (int i = 0; i < toProcess; i++) {
                placeOne(world, job, batch.get(job.batchOffset++), config);
            }
            remaining -= toProcess;
            if (job.batchOffset >= batch.size()) {
                job.batchIndex++;
                job.batchOffset = 0;
            }
        }
        sendProgress(job);
        if (job.batchIndex >= job.chunkBatches.size()) {
            job.record.total = job.placements.size();
            job.record.placed = job.placed;
            job.record.skipped = job.skipped;
            job.record.status = job.cancelled ? "cancelled" : "completed";
            job.finished = true;
        }
    }

    private static void placeOne(ServerWorld world, Job job, PlacementSpec placement, CatenaryConfig config) {
        BlockPos pos = new BlockPos(placement.x, placement.y, placement.z);
        if (config.checkbox.preventNonMsdGeneration && !CatenaryConfig.isMsdBlockId(placement.blockId)) {
            job.skipped++;
            return;
        }
        BlockState previous = world.getBlockState(pos);
        if (!previous.isReplaceable()) {
            job.skipped++;
            return;
        }
        BlockState next = PlacementStates.resolve(placement.blockId, placement.yaw);
        if (next == null) {
            job.skipped++;
            return;
        }
        BatchRecord.BlockChange change = new BatchRecord.BlockChange();
        change.x = placement.x;
        change.y = placement.y;
        change.z = placement.z;
        change.blockId = placement.blockId;
        recordPreviousState(world, pos, previous, change);
        boolean placed = world.setBlockState(pos, next, Block.NOTIFY_ALL);
        if (placed) {
            job.record.changes.add(change);
            job.placed++;
        } else {
            job.skipped++;
        }
    }

    private static void recordPreviousState(ServerWorld world, BlockPos pos, BlockState previous,
                                            BatchRecord.BlockChange change) {
        change.previousBlockId = Registries.BLOCK.getId(previous.getBlock()).toString();
        change.previousProperties = new LinkedHashMap<>();
        for (Map.Entry<Property<?>, Comparable<?>> entry : previous.getEntries().entrySet()) {
            change.previousProperties.put(entry.getKey().getName(), propertyValueName(entry.getKey(), entry.getValue()));
        }
        BlockEntity blockEntity = world.getBlockEntity(pos);
        if (blockEntity != null) {
            try {
                change.previousBlockEntity = blockEntity.createNbtWithIdentifyingData().toString();
            } catch (Exception e) {
                MtrCatenaryTool.LOGGER.warn("Failed to save previous block entity: {}", e.getMessage());
            }
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static String propertyValueName(Property property, Comparable value) {
        return property.name(value);
    }

    private static void tickRollback(MinecraftServer server, ServerWorld world, Job job) {
        List<BatchRecord.BlockChange> changes = job.record.changes;
        int steps = 0;
        while (steps++ < BLOCKS_PER_TICK && job.rollbackIndex >= 0) {
            BatchRecord.BlockChange change = changes.get(job.rollbackIndex--);
            BlockPos pos = new BlockPos(change.x, change.y, change.z);
            BlockState currentState = world.getBlockState(pos);
            String currentId = Registries.BLOCK.getId(currentState.getBlock()).toString();
            if (!currentId.equals(change.blockId)) {
                job.skipped++;
                continue;
            }
            BlockState previous = restorePreviousState(change);
            if (previous == null) {
                previous = net.minecraft.block.Blocks.AIR.getDefaultState();
            }
            if (world.setBlockState(pos, previous, Block.NOTIFY_ALL)) {
                restoreBlockEntity(world, pos, change.previousBlockEntity);
                job.restored++;
            } else {
                job.skipped++;
            }
        }
        sendProgress(job);
        if (job.rollbackIndex < 0) {
            job.record.status = "rolled_back";
            job.finished = true;
        }
    }

    private static void finishJob(MinecraftServer server, Job job) {
        ServerPlayerEntity player = playerOf(server, job.playerId);
        if ("place".equals(job.type)) {
            if (job.cancelled) {
                job.record.status = "cancelled";
            }
            job.record.total = job.placements.size();
            job.record.placed = job.placed;
            job.record.skipped = job.skipped;
            job.record.mode = job.mode == null ? "all" : job.mode;
            if (!job.record.changes.isEmpty() || "completed".equals(job.record.status)) {
                ensureLoaded();
                job.record.id = nextBatchId++;
                job.record.createdAt = System.currentTimeMillis();
                job.record.player = job.playerName == null ? "" : job.playerName;
                job.record.dimension = job.dimension;
                history.add(job.record);
                trimHistory();
                saveBatches();
            }
            GenerationStatus status = new GenerationStatus();
            status.type = "place";
            status.done = true;
            status.success = true;
            status.batchId = job.record.id;
            status.placed = job.placed;
            status.total = job.placements.size();
            status.skipped = job.skipped;
            setMessage(status, job.cancelled
                            ? "message.mtr_catenary_tool.place_result_cancelled"
                            : "message.mtr_catenary_tool.place_result_done",
                    job.record.id, job.placed, status.total, job.skipped);
            sendStatus(player, status);
        } else {
            if (job.cancelled && job.rollbackIndex >= 0) {
                job.record.status = "partial";
            } else {
                job.record.status = "rolled_back";
            }
            saveBatches();
            GenerationStatus status = new GenerationStatus();
            status.type = "rollback";
            status.done = true;
            status.success = true;
            status.batchId = job.record.id;
            status.restored = job.restored;
            status.skipped = job.skipped;
            status.total = job.total;
            setMessage(status, job.cancelled && job.rollbackIndex >= 0
                            ? "message.mtr_catenary_tool.rollback_result_cancelled"
                            : "message.mtr_catenary_tool.rollback_result_done",
                    job.record.id, job.restored, job.skipped);
            sendStatus(player, status);
        }
    }

    private static void failJob(MinecraftServer server, Job job, String key, Object... args) {
        ServerPlayerEntity player = playerOf(server, job.playerId);
        sendStatus(player, failure(job.type, key, args));
    }

    private static void sendProgress(Job job) {
        int done = "place".equals(job.type) ? job.placed + job.skipped : job.restored + job.skipped;
        int total = Math.max(1, job.total > 0 ? job.total : (job.placements == null ? 1 : job.placements.size()));
        int percent = (int) Math.floor(done * 100.0 / total);
        if (percent < job.lastProgressPercent + 20 && done < total) {
            return;
        }
        job.lastProgressPercent = percent;
        GenerationStatus status = new GenerationStatus();
        status.type = job.type;
        status.progress = true;
        status.batchId = job.record.id;
        status.placed = job.placed;
        status.restored = job.restored;
        status.total = total;
        status.skipped = job.skipped;
        setMessage(status, "place".equals(job.type)
                ? "message.mtr_catenary_tool.progress_place"
                : "message.mtr_catenary_tool.progress_rollback", percent);
        ServerPlayerEntity player = currentPlayer(job);
        sendStatus(player, status);
    }

    private static ServerPlayerEntity currentPlayer(Job job) {
        MinecraftServer server = currentServer;
        if (server == null || job.playerId == null) {
            return null;
        }
        return playerOf(server, job.playerId);
    }

    private static volatile MinecraftServer currentServer;

    private static ServerPlayerEntity playerOf(MinecraftServer server, UUID uuid) {
        if (server == null || uuid == null) {
            return null;
        }
        return server.getPlayerManager().getPlayer(uuid);
    }

    private static void sendStatus(ServerPlayerEntity player, GenerationStatus status) {
        if (player == null) {
            return;
        }
        if (ServerPlayNetworking.canSend(player, CHANNEL_STATUS)) {
            PacketByteBuf buf = PacketByteBufs.create();
            buf.writeString(GSON.toJson(status));
            ServerPlayNetworking.send(player, CHANNEL_STATUS, buf);
        } else if (status.done && status.message != null) {
            player.sendMessage(Text.literal(status.message), false);
        }
    }

    private static void setMessage(GenerationStatus status, String key, Object... args) {
        status.messageKey = key;
        status.messageArgs = new ArrayList<>();
        for (Object arg : args) {
            status.messageArgs.add(String.valueOf(arg));
        }
        status.message = Text.translatable(key, args).getString();
    }

    private static GenerationStatus failure(String type, String key, Object... args) {
        GenerationStatus status = new GenerationStatus();
        status.type = type;
        status.done = true;
        status.success = false;
        setMessage(status, key, args);
        return status;
    }

    private static ServerWorld resolveWorld(MinecraftServer server, String dimension) {
        currentServer = server;
        Identifier id = Identifier.tryParse(dimension == null ? "minecraft:overworld" : dimension);
        if (id == null) {
            id = new Identifier("minecraft", "overworld");
        }
        return server.getWorld(RegistryKey.of(RegistryKeys.WORLD, id));
    }

    private static BlockState restorePreviousState(BatchRecord.BlockChange change) {
        BlockState state = PlacementStates.resolveBlockId(change.previousBlockId);
        if (state == null) {
            return null;
        }
        if (change.previousProperties != null) {
            for (Map.Entry<String, String> entry : change.previousProperties.entrySet()) {
                state = applyProperty(state, entry.getKey(), entry.getValue());
            }
        }
        return state;
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private static BlockState applyProperty(BlockState state, String name, String value) {
        for (Property property : state.getProperties()) {
            if (property.getName().equals(name)) {
                Optional<?> parsed = property.parse(value);
                if (parsed.isPresent()) {
                    return state.with(property, (Comparable) parsed.get());
                }
                break;
            }
        }
        return state;
    }

    private static void restoreBlockEntity(ServerWorld world, BlockPos pos, String nbtString) {
        if (nbtString == null || nbtString.isEmpty()) {
            return;
        }
        try {
            NbtCompound nbt = StringNbtReader.parse(nbtString);
            BlockEntity blockEntity = world.getBlockEntity(pos);
            if (blockEntity != null) {
                blockEntity.readNbt(nbt);
                blockEntity.markDirty();
            }
        } catch (Exception e) {
            MtrCatenaryTool.LOGGER.warn("Failed to restore previous block entity: {}", e.getMessage());
        }
    }

    private static BatchRecord findBatch(long batchId) {
        ensureLoaded();
        if (batchId <= 0L) {
            for (int i = history.size() - 1; i >= 0; i--) {
                BatchRecord record = history.get(i);
                if (!"rolled_back".equals(record.status) && record.changes != null && !record.changes.isEmpty()) {
                    return record;
                }
            }
            return null;
        }
        for (BatchRecord record : history) {
            if (record.id == batchId) {
                return record;
            }
        }
        return null;
    }

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        Path path = batchesPath();
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            String json = Files.readString(path, StandardCharsets.UTF_8);
            BatchFile file = GSON.fromJson(json, BatchFile.class);
            if (file != null) {
                nextBatchId = Math.max(1L, file.nextBatchId);
                if (file.batches != null) {
                    history.clear();
                    for (BatchRecord record : file.batches) {
                        if (record != null && record.changes != null) {
                            history.add(record);
                            nextBatchId = Math.max(nextBatchId, record.id + 1L);
                        }
                    }
                }
            }
        } catch (Exception e) {
            MtrCatenaryTool.LOGGER.warn("Failed to read batch records: {}", e.getMessage());
        }
    }

    private static void saveBatches() {
        Path path = batchesPath();
        try {
            Files.createDirectories(path.getParent());
            BatchFile file = new BatchFile();
            file.nextBatchId = nextBatchId;
            file.batches = new ArrayList<>(history);
            Files.writeString(path, GSON.toJson(file), StandardCharsets.UTF_8);
        } catch (IOException e) {
            MtrCatenaryTool.LOGGER.warn("Failed to save batch records: {}", e.getMessage());
        }
    }

    private static void trimHistory() {
        while (history.size() > MAX_HISTORY) {
            history.remove(0);
        }
    }

    private static Path batchesPath() {
        return FabricLoader.getInstance().getConfigDir().resolve("mtr-catenary-tool-batches.json");
    }

    private static final class BatchFile {
        public long nextBatchId = 1L;
        public List<BatchRecord> batches = new ArrayList<>();
    }

    private static final class Job {
        final String type;
        final String dimension;
        final UUID playerId;
        final String playerName;
        final List<PlacementSpec> placements;
        final BatchRecord record;
        List<List<PlacementSpec>> chunkBatches;
        int batchIndex;
        int batchOffset;
        int rollbackIndex = -1;
        int placed;
        int skipped;
        int restored;
        int total;
        int lastProgressPercent = -1;
        String mode = "all";
        boolean cancelled;
        boolean finished;

        Job(String type, String dimension, UUID playerId, String playerName,
            List<PlacementSpec> placements, BatchRecord record) {
            this.type = type;
            this.dimension = dimension;
            this.playerId = playerId;
            this.playerName = playerName;
            this.placements = placements == null ? List.of() : placements;
            this.record = record == null ? new BatchRecord() : record;
            this.total = this.placements.size();
        }
    }
}
