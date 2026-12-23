package com.mc123.fragileglue;

import dev.ryanhcode.sable.api.block.BlockSubLevelCollisionShape;
import dev.ryanhcode.sable.api.block.BlockWithSubLevelCollisionCallback;
import dev.ryanhcode.sable.api.physics.PhysicsPipeline;
import dev.ryanhcode.sable.api.physics.collider.SableCollisionContext;
import dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState;
import dev.ryanhcode.sable.physics.config.block_properties.PhysicsBlockPropertyHelper;
import dev.ryanhcode.sable.physics.impl.rapier.Rapier3D;
import dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsScene;
import dev.ryanhcode.sable.physics.impl.rapier.collider.PhysicsColliderBlockGetter;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderBakery;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderData;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.ryanhcode.sable.util.LevelAccelerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.TntBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Vector3d;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;

/**
 * Sable physics integration for Fragile Glue.
 *
 * <p>Sable attaches block collision callbacks while baking a Rapier voxel collider. That
 * cache is normally keyed by BlockState only, which cannot express "only blocks inside this
 * region". We therefore build a second collider per BlockState whose callback is our region
 * aware FragileGlueCollisionCallback, and choose it position-by-position while uploading a
 * chunk section. Only covered blocks are converted to Sable's CORNER/callback voxel state.</p>
 */
public final class FragileGluePhysics {
    private static final Map<RapierVoxelColliderBakery, Map<BlockState, RapierVoxelColliderData>> GLUE_COLLIDERS =
            Collections.synchronizedMap(new WeakHashMap<>());
    private static final Method RAPIER_ADD_CHUNK = findAddChunk();
    private static final Method RAPIER_SCENE_HANDLE = findSceneHandle();

    private FragileGluePhysics() {
    }

    private static Method findAddChunk() {
        try {
            Method method = Rapier3D.class.getDeclaredMethod(
                    "addChunk", long.class, int.class, int.class, int.class, int[].class, boolean.class, int.class);
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    private static Method findSceneHandle() {
        try {
            Method method = RapierPhysicsScene.class.getDeclaredMethod("handle");
            method.setAccessible(true);
            return method;
        } catch (NoSuchMethodException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    public static long sceneHandle(RapierPhysicsScene scene) {
        try {
            return (Long) RAPIER_SCENE_HANDLE.invoke(scene);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot read Rapier physics scene handle", e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Cannot read Rapier physics scene handle", cause);
        }
    }

    /** Rapier3D.addChunk is package-private; the pipeline mixin calls through this bridge. */
    public static void addChunk(RapierPhysicsScene scene, int x, int y, int z, int[] data, boolean global, int id) {
        try {
            RAPIER_ADD_CHUNK.invoke(null, sceneHandle(scene), x, y, z, data, global, id);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("Cannot invoke Rapier3D.addChunk", e);
        } catch (InvocationTargetException e) {
            Throwable cause = e.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            throw new IllegalStateException("Rapier3D.addChunk failed", cause);
        }
    }

    public static void changeBlock(RapierPhysicsScene scene, int x, int y, int z, int packedState) {
        Rapier3D.changeBlock(sceneHandle(scene), x, y, z, packedState);
    }

    public static VoxelNeighborhoodState stateFor(
            LevelAccelerator accelerator,
            BlockPos pos,
            LevelChunk chunk,
            BlockState state,
            boolean covered
    ) {
        VoxelNeighborhoodState base = VoxelNeighborhoodState.getState(accelerator, pos, chunk);
        if (base == VoxelNeighborhoodState.EMPTY || base == VoxelNeighborhoodState.CORNER) {
            return base;
        }
        if (state.getBlock() instanceof TntBlock) {
            return base;
        }
        if (BlockWithSubLevelCollisionCallback.hasCallback(state)) {
            return base;
        }
        return covered ? VoxelNeighborhoodState.CORNER : base;
    }

    public static RapierVoxelColliderData colliderFor(
            RapierVoxelColliderBakery bakery,
            BlockState state,
            BlockPos pos,
            boolean covered
    ) {
        RapierVoxelColliderData original = bakery.getPhysicsDataForBlock(state);
        if (original == null) {
            return null;
        }
        if (state.getBlock() instanceof TntBlock
                || VoxelNeighborhoodState.isLiquid(state)
                || BlockWithSubLevelCollisionCallback.hasCallback(state)
                || !covered) {
            return original;
        }
        return glueCollider(bakery, state);
    }

    private static RapierVoxelColliderData glueCollider(RapierVoxelColliderBakery bakery, BlockState state) {
        Map<BlockState, RapierVoxelColliderData> perBakery = GLUE_COLLIDERS.computeIfAbsent(bakery, ignored -> new HashMap<>());
        return perBakery.computeIfAbsent(state, ignored -> buildGlueCollider(bakery, state));
    }

    /**
     * Mirrors Sable 2.0.6's RapierVoxelColliderBakery#buildPhysicsDataForBlock, substituting
     * our region-aware callback for the null callback of an ordinary block.
     */
    private static RapierVoxelColliderData buildGlueCollider(RapierVoxelColliderBakery bakery, BlockState state) {
        boolean liquid = VoxelNeighborhoodState.isLiquid(state);
        double friction = PhysicsBlockPropertyHelper.getFriction(state);
        double volume = PhysicsBlockPropertyHelper.getVolume(state);
        double restitution = PhysicsBlockPropertyHelper.getRestitution(state);

        RapierVoxelColliderData entry = Rapier3D.createVoxelColliderEntry(
                friction, volume, restitution, liquid, FragileGlueCollisionCallback.INSTANCE);
        if (liquid) {
            entry.addBox(new Vector3d(), new Vector3d(1.0D, 1.0D, 1.0D));
            return entry;
        }

        PhysicsColliderBlockGetter collisionGetter = new PhysicsColliderBlockGetter(bakery.getLevel());
        collisionGetter.setup(state);
        Block block = state.getBlock();
        VoxelShape shape;
        if (block instanceof BlockSubLevelCollisionShape extension) {
            shape = extension.getSubLevelCollisionShape(collisionGetter, state);
        } else {
            shape = state.getCollisionShape(collisionGetter, BlockPos.ZERO, SableCollisionContext.get());
        }
        collisionGetter.setup(Blocks.AIR.defaultBlockState());
        if (shape.isEmpty()) {
            return RapierVoxelColliderData.EMPTY;
        }

        shape.forAllBoxes((minX, minY, minZ, maxX, maxY, maxZ) -> entry.addBox(
                new Vector3d(
                        Math.max(minX, 0.0D), Math.max(minY, 0.0D), Math.max(minZ, 0.0D)),
                new Vector3d(
                        Math.min(maxX, 1.0D), Math.min(maxY, 1.0D), Math.min(maxZ, 1.0D))));
        return entry;
    }

    /** Re-uploads every already-loaded chunk section touched by the given box. */
    public static void refreshSectionAt(ServerLevel level, BlockPos anyBlockInSection) {
        SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(level);
        if (system == null) {
            return;
        }
        int sx = anyBlockInSection.getX() >> 4;
        int sy = anyBlockInSection.getY() >> 4;
        int sz = anyBlockInSection.getZ() >> 4;
        if (sy < level.getMinSection() || sy >= level.getMaxSection()) {
            return;
        }
        LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
        if (chunk == null) {
            return;
        }
        LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(sy));
        system.getPipeline().handleChunkSectionAddition(section, sx, sy, sz, true);
    }

    /** Re-uploads every already-loaded chunk section touched by the given box. */
    public static void refresh(ServerLevel level, AABB bounds) {
        SubLevelPhysicsSystem system = SubLevelPhysicsSystem.get(level);
        if (system == null || !boundsFinite(bounds)) {
            return;
        }

        PhysicsPipeline pipeline = system.getPipeline();
        int minX = SectionPos.blockToSectionCoord((int) Math.floor(bounds.minX));
        int maxX = SectionPos.blockToSectionCoord((int) Math.floor(bounds.maxX));
        int minZ = SectionPos.blockToSectionCoord((int) Math.floor(bounds.minZ));
        int maxZ = SectionPos.blockToSectionCoord((int) Math.floor(bounds.maxZ));
        int minY = Math.max(level.getMinSection(), SectionPos.blockToSectionCoord((int) Math.floor(bounds.minY)));
        int maxY = Math.min(level.getMaxSection() - 1, SectionPos.blockToSectionCoord((int) Math.floor(bounds.maxY)));

        for (int sx = minX; sx <= maxX; sx++) {
            for (int sz = minZ; sz <= maxZ; sz++) {
                LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
                if (chunk == null) {
                    continue;
                }
                for (int sy = minY; sy <= maxY; sy++) {
                    LevelChunkSection section = chunk.getSection(level.getSectionIndexFromSectionY(sy));
                    pipeline.handleChunkSectionAddition(section, sx, sy, sz, true);
                }
            }
        }
    }

    public static void refreshUnion(ServerLevel level, AABB first, AABB second) {
        if (!boundsFinite(first) || !boundsFinite(second)) {
            return;
        }
        refresh(level, new AABB(
                Math.min(first.minX, second.minX), Math.min(first.minY, second.minY), Math.min(first.minZ, second.minZ),
                Math.max(first.maxX, second.maxX), Math.max(first.maxY, second.maxY), Math.max(first.maxZ, second.maxZ)
        ));
    }

    private static boolean boundsFinite(AABB bounds) {
        return Double.isFinite(bounds.minX) && Double.isFinite(bounds.minY) && Double.isFinite(bounds.minZ)
                && Double.isFinite(bounds.maxX) && Double.isFinite(bounds.maxY) && Double.isFinite(bounds.maxZ);
    }
}
