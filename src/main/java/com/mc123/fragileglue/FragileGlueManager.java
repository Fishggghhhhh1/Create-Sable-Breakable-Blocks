package com.mc123.fragileglue;

import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Cached per-level registry of Fragile Glue regions with a section-grid spatial index.
 *
 * <p>Physics chunk uploads call the coverage query thousands of times per section, and
 * collision callbacks call it again for every contact. Re-walking all loaded entities and
 * all glue AABBs there made large glued structures very slow. This cache is invalidated only
 * when a glue entity is added/removed/moved/resized, and each lookup inspects only the glue
 * boxes registered in the queried 16x16x16 section.</p>
 */
public final class FragileGlueManager {
    private static final Map<ServerLevel, Snapshot> CACHE =
            Collections.synchronizedMap(new WeakHashMap<>());

    private FragileGlueManager() {
    }

    public static Snapshot snapshot(ServerLevel level) {
        Snapshot snapshot = CACHE.get(level);
        if (snapshot == null) {
            snapshot = build(level);
            CACHE.put(level, snapshot);
        }
        return snapshot;
    }

    /** Called whenever a glue entity is added, removed, moved or resized. */
    public static void invalidate(Level level) {
        if (level instanceof ServerLevel serverLevel) {
            CACHE.remove(serverLevel);
        }
    }

    public static List<FragileGlueEntity> activeIn(ServerLevel level) {
        return snapshot(level).glues;
    }

    public static boolean covers(List<FragileGlueEntity> glues, BlockPos pos) {
        for (FragileGlueEntity glue : glues) {
            if (!glue.isRemoved() && glue.contains(pos)) {
                return true;
            }
        }
        return false;
    }

    public static boolean isBlockCovered(ServerLevel level, BlockPos pos) {
        return snapshot(level).covers(pos);
    }

    private static Snapshot build(ServerLevel level) {
        List<FragileGlueEntity> glues = new ArrayList<>();
        for (Entity entity : level.getAllEntities()) {
            if (entity instanceof FragileGlueEntity glue && !glue.isRemoved()) {
                glues.add(glue);
            }
        }

        Long2ObjectMap<List<FragileGlueEntity>> cells = new Long2ObjectOpenHashMap<>();
        for (FragileGlueEntity glue : glues) {
            AABB box = glue.getBoundingBox();
            int minX = (int) Math.floor(box.minX);
            int minY = (int) Math.floor(box.minY);
            int minZ = (int) Math.floor(box.minZ);
            int maxX = (int) Math.ceil(box.maxX) - 1;
            int maxY = (int) Math.ceil(box.maxY) - 1;
            int maxZ = (int) Math.ceil(box.maxZ) - 1;
            if (maxX < minX || maxY < minY || maxZ < minZ) {
                continue;
            }
            for (int sx = minX >> 4; sx <= maxX >> 4; sx++) {
                for (int sy = minY >> 4; sy <= maxY >> 4; sy++) {
                    for (int sz = minZ >> 4; sz <= maxZ >> 4; sz++) {
                        long key = SectionPos.asLong(sx, sy, sz);
                        List<FragileGlueEntity> list = cells.get(key);
                        if (list == null) {
                            list = new ArrayList<>(2);
                            cells.put(key, list);
                        }
                        list.add(glue);
                    }
                }
            }
        }
        return new Snapshot(glues, cells);
    }

    /** Immutable snapshot for one ServerLevel, valid until a glue region changes. */
    public static final class Snapshot {
        private final List<FragileGlueEntity> glues;
        private final Long2ObjectMap<List<FragileGlueEntity>> cells;

        private Snapshot(List<FragileGlueEntity> glues, Long2ObjectMap<List<FragileGlueEntity>> cells) {
            this.glues = List.copyOf(glues);
            this.cells = cells;
        }

        public List<FragileGlueEntity> glues() {
            return glues;
        }

        /** Candidate glue regions intersecting the given 16x16x16 chunk section. */
        public List<FragileGlueEntity> cellsForSection(int sectionX, int sectionY, int sectionZ) {
            List<FragileGlueEntity> list = cells.get(SectionPos.asLong(sectionX, sectionY, sectionZ));
            return list == null ? List.of() : list;
        }

        public boolean covers(BlockPos pos) {
            List<FragileGlueEntity> list = cells.get(SectionPos.asLong(
                    pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4));
            return list != null && FragileGlueManager.covers(list, pos);
        }
    }
}
