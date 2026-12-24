package com.mc123.fragileglue;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.Containers;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.IceBlock;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.joml.Vector3d;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Defers blocks broken by Fragile Glue collisions until the end of the current server tick.
 *
 * <p>Sable invokes BlockSubLevelCollisionCallback from inside the native Rapier3D.step()
 * call. Breaking a block directly there makes Sable's handleBlockChange bake a collider for
 * the new/neighbouring block state, which calls Rapier3D.newVoxelCollider() re-entrantly
 * while step() is still on the native stack. The Rapier native library deadlocks on that
 * re-entrant call.</p>
 *
 * <p>So the callback only queues the break and keeps the collision for this physics step.
 * ServerTickEvent.Post runs after the physics step has fully returned; Sable can then
 * process the block change and bake colliders safely.</p>
 */
public final class FragileGluePendingBreaks {
    private static final Map<ServerLevel, Map<BlockPos, Vector3d>> PENDING = new WeakHashMap<>();

    private FragileGluePendingBreaks() {
    }

    public static void queue(ServerLevel level, BlockPos pos, Vector3d hitPos) {
        Map<BlockPos, Vector3d> levelQueue = PENDING.computeIfAbsent(level, ignored -> new LinkedHashMap<>());
        levelQueue.putIfAbsent(pos.immutable(), new Vector3d(hitPos));
    }

    public static void processAll() {
        if (PENDING.isEmpty()) {
            return;
        }
        List<Map.Entry<ServerLevel, Map<BlockPos, Vector3d>>> snapshot = new ArrayList<>(PENDING.entrySet());
        PENDING.clear();

        for (Map.Entry<ServerLevel, Map<BlockPos, Vector3d>> levelEntry : snapshot) {
            ServerLevel level = levelEntry.getKey();
            for (Map.Entry<BlockPos, Vector3d> breakEntry : levelEntry.getValue().entrySet()) {
                BlockPos pos = breakEntry.getKey();
                if (!FragileGlueManager.isBlockCovered(level, pos)) {
                    continue;
                }
                BlockState state = level.getBlockState(pos);
                if (state.isAir() || state.liquid()
                        || state.getBlock() instanceof TntBlock
                        || !Double.isFinite(FragileGlueStrengthTable.requiredImpactVelocity(state))) {
                    continue;
                }
                breakWithoutItemDrop(level, pos, state);
            }
        }
    }

    /**
     * Break the block like Sable's fragile callback, but without dropping the block item or
     * block loot. Containers spill their inventory first (double chests use the combined
     * inventory) and are cleared so the subsequent block removal cannot duplicate the drops.
     * Ice still melts into water as in Sable's fragile callback.
     */
    private static void breakWithoutItemDrop(ServerLevel level, BlockPos pos, BlockState state) {
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity instanceof Container container) {
            Container toDrop = container;
            if (state.getBlock() instanceof ChestBlock chestBlock) {
                Container combined = ChestBlock.getContainer(chestBlock, state, level, pos, true);
                if (combined != null) {
                    toDrop = combined;
                }
            }
            Containers.dropContents(level, pos, toDrop);
            toDrop.clearContent();
            if (toDrop != container) {
                container.clearContent();
            }
        }

        level.destroyBlock(pos, false);
        if (state.getBlock() instanceof IceBlock) {
            BlockState below = level.getBlockState(pos.below());
            if (below.blocksMotion() || below.liquid()) {
                level.setBlockAndUpdate(pos, IceBlock.meltsInto());
            }
        }
    }
}
