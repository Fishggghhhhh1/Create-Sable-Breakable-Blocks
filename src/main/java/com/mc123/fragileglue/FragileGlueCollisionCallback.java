package com.mc123.fragileglue;

import dev.ryanhcode.sable.api.physics.callback.BlockSubLevelCollisionCallback;
import dev.ryanhcode.sable.companion.math.JOMLConversion;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.TntBlock;
import org.joml.Vector3d;

/**
 * Collision callback installed on blocks covered by a Fragile Glue region.
 *
 * <p>Sable's vanilla fragile callback uses a fixed 4.0 trigger velocity. Here the trigger is
 * relative to that leaf baseline and grows with vanilla destroy speed ("hardness"):
 * {@code required = 0.65 * 4.0 * sqrt(max(hardness, 0.05) / 0.2)}. The 0.65 multiplier makes
 * every block requirement 35% lower (easier to break). Stone (1.5) needs about 7.12 and an
 * iron block (5.0) about 13.0. Unbreakable blocks (hardness < 0) are skipped.</p>
 */
public final class FragileGlueCollisionCallback implements BlockSubLevelCollisionCallback {
    public static final FragileGlueCollisionCallback INSTANCE = new FragileGlueCollisionCallback();

    public static final double LEAF_BASE_IMPACT_VELOCITY = 4.0D;
    public static final double LEAF_REFERENCE_HARDNESS = 0.2D;
    public static final double MINIMUM_EFFECTIVE_HARDNESS = 0.05D;
    public static final double IMPACT_VELOCITY_MULTIPLIER = 0.65D;

    private FragileGlueCollisionCallback() {
    }

    public static double requiredImpactVelocity(double vanillaHardness) {
        if (vanillaHardness < 0.0D) {
            return Double.POSITIVE_INFINITY;
        }
        double effective = Math.max(vanillaHardness, MINIMUM_EFFECTIVE_HARDNESS);
        return LEAF_BASE_IMPACT_VELOCITY * Math.sqrt(effective / LEAF_REFERENCE_HARDNESS)
                * IMPACT_VELOCITY_MULTIPLIER;
    }

    @Override
    public CollisionResult sable$onCollision(
            BlockPos pos,
            BlockPos otherHitBlockPos,
            Vector3d hitPos,
            double impactVelocity
    ) {
        SubLevelPhysicsSystem system = SubLevelPhysicsSystem.getCurrentlySteppingSystem();
        ServerLevel level = system.getLevel();

        if (impactVelocity <= 0.0D || !FragileGlueManager.isBlockCovered(level, pos)) {
            return CollisionResult.NONE;
        }

        BlockState state = level.getBlockState(pos);
        if (state.isAir() || state.liquid() || state.getBlock() instanceof TntBlock) {
            return CollisionResult.NONE;
        }

        double hardness = state.getDestroySpeed(level, pos);
        double required = requiredImpactVelocity(hardness);
        if (!Double.isFinite(required)
                || impactVelocity * impactVelocity < required * required) {
            return CollisionResult.NONE;
        }

        // Never destroy blocks inside the native Rapier step. Doing so re-enters Sable's
        // collider baking (Rapier3D.newVoxelCollider) and deadlocks the physics thread.
        FragileGluePendingBreaks.queue(level, pos, hitPos);
        return CollisionResult.NONE;
    }
}
