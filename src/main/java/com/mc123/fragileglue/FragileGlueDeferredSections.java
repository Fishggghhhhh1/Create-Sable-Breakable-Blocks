package com.mc123.fragileglue;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Defers Rapier physics chunk-cell updates that Sable requests from inside the native
 * Rapier3D.step() callback.
 *
 * <p>Sable's own TNT/natural fragile callbacks call Level.setBlock during the native step.
 * That triggers SableCommonEvents.handleBlockChange -> our pipeline mixin, whose neighbour
 * scan may need a not-yet-cached collider and call Rapier3D.newVoxelCollider re-entrantly.
 * Rapier deadlocks if newVoxelCollider is entered while step() is on the stack. In that
 * window we only remember the affected chunk sections and rebuild them at ServerTickEvent.Post,
 * after the native step has completely returned.</p>
 */
public final class FragileGlueDeferredSections {
    private static final Map<ServerLevel, Set<BlockPos>> PENDING = new WeakHashMap<>();

    private FragileGlueDeferredSections() {
    }

    public static void queue(ServerLevel level, BlockPos changedBlock) {
        PENDING.computeIfAbsent(level, ignored -> new HashSet<>()).add(changedBlock.immutable());
    }

    public static void processAll() {
        if (PENDING.isEmpty()) {
            return;
        }
        List<Map.Entry<ServerLevel, Set<BlockPos>>> snapshot = new ArrayList<>(PENDING.entrySet());
        PENDING.clear();
        for (Map.Entry<ServerLevel, Set<BlockPos>> entry : snapshot) {
            ServerLevel level = entry.getKey();
            for (BlockPos pos : entry.getValue()) {
                FragileGluePhysics.refreshSectionAt(level, pos);
            }
        }
    }
}
