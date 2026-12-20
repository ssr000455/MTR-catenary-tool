package org.mtr.catenarytool.generation;

import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldView;
import org.mtr.catenarytool.MtrCatenaryTool;

import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 支撑站点环境探测：隧道（上方有实心顶）、桥梁（下方悬空）、站台（附近有站台方块）、
 * 道岔/邻线（附近存在偏离轨道中心线的 rail 方块）。带短时缓存避免每帧重复读取方块。
 */
public final class SupportSiteInspector {

    public static final class Site {
        public SupportEnvironment environment = SupportEnvironment.GROUND;
        public boolean platformNear;
        public boolean turnoutNear;
    }

    private static final long CACHE_TTL_MS = 500L;
    private static final int MAX_CACHE = 4096;
    private static final Map<Long, CachedSite> CACHE = new LinkedHashMap<>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Long, CachedSite> eldest) {
            return size() > MAX_CACHE;
        }
    };

    private static final class CachedSite {
        final Site site;
        final long time;

        CachedSite(Site site, long time) {
            this.site = site;
            this.time = time;
        }
    }

    private SupportSiteInspector() {
    }

    public static Site inspect(BlockView world, double centerX, double centerY, double centerZ,
                               double poleX, double poleZ, double height, double tangentX, double tangentZ) {
        Site empty = new Site();
        if (world == null) {
            return empty;
        }
        int cx = floor(centerX);
        int cy = floor(centerY);
        int cz = floor(centerZ);
        long now = System.currentTimeMillis();
        long key = cacheKey(world, cx, cy, cz);
        CachedSite cached = CACHE.get(key);
        if (cached != null && now - cached.time < CACHE_TTL_MS) {
            return cached.site;
        }
        Site site = detect(world, cx, cy, cz, floor(poleX), floor(poleZ), height, tangentX, tangentZ);
        if (CACHE.size() > 0 && now - cacheStamp() > CACHE_TTL_MS * 4) {
            evict(now);
        }
        CACHE.put(key, new CachedSite(site, now));
        return site;
    }

    private static long lastEvict = 0L;

    private static long cacheStamp() {
        return lastEvict;
    }

    private static void evict(long now) {
        lastEvict = now;
        Iterator<Map.Entry<Long, CachedSite>> iterator = CACHE.entrySet().iterator();
        while (iterator.hasNext()) {
            if (now - iterator.next().getValue().time >= CACHE_TTL_MS) {
                iterator.remove();
            }
        }
    }

    private static Site detect(BlockView world, int cx, int cy, int cz, int poleX, int poleZ,
                               double height, double tangentX, double tangentZ) {
        Site site = new Site();
        int topY = floor(cy + Math.max(1.0, height));
        for (int y = topY + 1; y <= topY + 4; y++) {
            if (isSolidAt(world, cx, y, cz) || isSolidAt(world, poleX, y, poleZ)) {
                site.environment = SupportEnvironment.TUNNEL;
                break;
            }
        }
        if (site.environment != SupportEnvironment.TUNNEL) {
            boolean groundBelow = false;
            for (int y = cy - 1; y >= cy - 3; y--) {
                if (isSolidAt(world, cx, y, cz)) {
                    groundBelow = true;
                    break;
                }
            }
            if (!groundBelow) {
                site.environment = SupportEnvironment.BRIDGE;
            }
        }
        double tx = tangentX;
        double tz = tangentZ;
        double len = Math.hypot(tx, tz);
        if (len < 1e-6) {
            tx = 1.0;
            tz = 0.0;
        } else {
            tx /= len;
            tz /= len;
        }
        double nx = -tz;
        double nz = tx;
        int radius = 2;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx == 0 && dz == 0) {
                    continue;
                }
                if (dx * dx + dz * dz > radius * radius + 1) {
                    continue;
                }
                int x = cx + dx;
                int z = cz + dz;
                if (isUnloaded(world, x, z)) {
                    continue;
                }
                for (int y = cy - 1; y <= cy + 1; y++) {
                    if (world.isOutOfHeightLimit(y)) {
                        continue;
                    }
                    BlockState state = world.getBlockState(new BlockPos(x, y, z));
                    if (state.isAir() || state.isLiquid()) {
                        continue;
                    }
                    Identifier id = Registries.BLOCK.getId(state.getBlock());
                    String path = id.getPath();
                    if (path.contains("platform")) {
                        site.platformNear = true;
                    }
                    if ("rail".equals(path) || path.endsWith("_rail")) {
                        double offsetX = x + 0.5 - cx;
                        double offsetZ = z + 0.5 - cz;
                        double lateral = Math.abs(offsetX * nx + offsetZ * nz);
                        if (lateral >= 0.75) {
                            site.turnoutNear = true;
                        }
                    }
                }
            }
        }
        return site;
    }

    private static boolean isSolidAt(BlockView world, int x, int y, int z) {
        if (world.isOutOfHeightLimit(y) || isUnloaded(world, x, z)) {
            return false;
        }
        BlockState state = world.getBlockState(new BlockPos(x, y, z));
        if (state.isAir() || state.isLiquid()) {
            return false;
        }
        Identifier id = Registries.BLOCK.getId(state.getBlock());
        if ("msd".equals(id.getNamespace()) || MtrCatenaryTool.MOD_ID.equals(id.getNamespace())) {
            return false;
        }
        return !state.isReplaceable();
    }

    private static boolean isUnloaded(BlockView world, int x, int z) {
        return world instanceof WorldView view && !view.isChunkLoaded(x >> 4, z >> 4);
    }

    private static long cacheKey(BlockView world, int cx, int cy, int cz) {
        long key = System.identityHashCode(world);
        key = key * 31L + cx;
        key = key * 31L + cy;
        key = key * 31L + cz;
        return key;
    }

    private static int floor(double value) {
        return (int) Math.floor(value);
    }
}
