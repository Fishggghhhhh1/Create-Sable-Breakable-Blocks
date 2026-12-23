package com.mc123.fragileglue;

import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.companion.math.BoundingBox3ic;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.simulated_team.simulated.service.SimConfigService;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.AABB;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Rebuilds Fragile Glue regions after Sable's heat-map splitter breaks a physical structure
 * into one or more sub-levels.
 *
 * <p>Old glue entities live in the source plot's coordinates. Split fragments move to new
 * plots, so the old regions no longer cover them. Around every split we record the old glue
 * regions and every fragment's old block bounds. Every resulting sub-level that originally
 * had blocks inside a glue region has all of its old glue removed and is re-glued over its
 * full local block bounding box. Each resulting box is divided into a grid of regions no
 * larger than the configured honey-glue placement limit (default 48 blocks per axis).</p>
 */
public final class FragileGlueSplitHandler {
    private static final ThreadLocal<Deque<SplitContext>> ACTIVE_SPLITS =
            ThreadLocal.withInitial(ArrayDeque::new);
    private static final List<ReGlueBatch> PENDING_REGLUES = new ArrayList<>();

    private FragileGlueSplitHandler() {
    }

    /** Called by the split mixin immediately before SubLevelHeatMapManager.split(). */
    public static SplitContext begin(ServerSubLevel source) {
        if (source.isRemoved() || !(source.getLevel() instanceof ServerLevel level)) {
            return null;
        }
        BoundingBox3ic sourceBounds = source.getPlot().getBoundingBox();
        if (sourceBounds == null || sourceBounds.volume() <= 0) {
            return null;
        }

        AABB sourceBox = boxOf(sourceBounds);
        List<FragileGlueEntity> glues = new ArrayList<>();
        for (FragileGlueEntity glue : FragileGlueManager.activeIn(level)) {
            if (glue.getBoundingBox().intersects(sourceBox)) {
                glues.add(glue);
            }
        }
        if (glues.isEmpty()) {
            return null;
        }

        ServerSubLevelContainer container = SubLevelContainer.getContainer(level);
        if (container == null) {
            return null;
        }
        Set<UUID> beforeIds = new HashSet<>();
        for (Object candidate : container.getAllSubLevels()) {
            if (candidate instanceof ServerSubLevel serverSubLevel) {
                beforeIds.add(serverSubLevel.getUniqueId());
            }
        }

        SplitContext context = new SplitContext(source, level, beforeIds, glues);
        ACTIVE_SPLITS.get().push(context);
        return context;
    }

    /** Registered as a Sable heat-map SplitListener while split() is running. */
    public static void onFragment(Level level, BoundingBox3ic expandedBounds, Collection<?> blocks) {
        Deque<SplitContext> stack = ACTIVE_SPLITS.get();
        SplitContext context = stack.peek();
        if (context == null || context.level != level || blocks.isEmpty()) {
            return;
        }

        BlockPos anchor = null;
        int minX = Integer.MAX_VALUE;
        int minY = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE;
        int maxY = Integer.MIN_VALUE;
        int maxZ = Integer.MIN_VALUE;
        for (Object block : blocks) {
            if (!(block instanceof BlockPos pos)) {
                continue;
            }
            if (anchor == null) {
                anchor = pos.immutable();
            }
            minX = Math.min(minX, pos.getX());
            minY = Math.min(minY, pos.getY());
            minZ = Math.min(minZ, pos.getZ());
            maxX = Math.max(maxX, pos.getX());
            maxY = Math.max(maxY, pos.getY());
            maxZ = Math.max(maxZ, pos.getZ());
        }
        if (anchor != null) {
            context.fragments.add(new Fragment(minX, minY, minZ, maxX, maxY, maxZ, anchor));
        }
    }

    /** Called by the split mixin after split() returns (or throws). */
    public static void end(SplitContext context, boolean successful) {
        Deque<SplitContext> stack = ACTIVE_SPLITS.get();
        if (context != null && !stack.isEmpty() && stack.peek() == context) {
            stack.pop();
            if (stack.isEmpty()) {
                ACTIVE_SPLITS.remove();
            }
        }
        if (context == null || !successful) {
            return;
        }

        ServerSubLevelContainer container = SubLevelContainer.getContainer(context.level);
        if (container == null) {
            return;
        }

        List<ResultRegion> results = new ArrayList<>();
        for (Object candidate : container.getAllSubLevels()) {
            if (!(candidate instanceof ServerSubLevel result) || result.isRemoved()) {
                continue;
            }
            BoundingBox3ic localBounds = result.getPlot().getBoundingBox();
            if (localBounds == null || localBounds.volume() <= 0) {
                continue;
            }

            boolean sourcePiece = result == context.source;
            AABB originalFragmentBox;
            if (sourcePiece) {
                originalFragmentBox = boxOf(localBounds);
            } else {
                if (context.beforeIds.contains(result.getUniqueId())) {
                    continue;
                }
                BlockPos plotAnchor = result.getPlot().getCenterBlock();
                Fragment matched = null;
                for (Fragment fragment : context.fragments) {
                    int dx = plotAnchor.getX() - fragment.anchor.getX();
                    int dy = plotAnchor.getY() - fragment.anchor.getY();
                    int dz = plotAnchor.getZ() - fragment.anchor.getZ();
                    // The fragment's original block bounds must lie inside the new plot bounds.
                    // Equality is not enough: Simulated's own SplitListener can append Create
                    // contraption blocks to the assembly after/before our listener, making the
                    // new plot bounds slightly larger than the recorded fragment bounds.
                    if (fragment.minX + dx >= localBounds.minX()
                            && fragment.minY + dy >= localBounds.minY()
                            && fragment.minZ + dz >= localBounds.minZ()
                            && fragment.maxX + dx <= localBounds.maxX()
                            && fragment.maxY + dy <= localBounds.maxY()
                            && fragment.maxZ + dz <= localBounds.maxZ()) {
                        matched = fragment;
                        break;
                    }
                }
                if (matched == null) {
                    continue;
                }
                originalFragmentBox = matched.toBox();
            }

            if (!intersectsAnyGlue(originalFragmentBox, context.glues)) {
                continue;
            }
            results.add(new ResultRegion(result, boxOf(localBounds)));
        }

        if (results.isEmpty()) {
            return;
        }

        // Defer the actual entity replacement until ServerTickEvent.Post. At this point
        // (inside SubLevelHeatMapManager.split -> SubLevelContainer.tick) Sable has not yet
        // ticked SubLevelTrackingSystem for the brand-new sub-levels, so new glue entities
        // spawned now would not be sent to any client. The old glue is also kept until the
        // same Post pass, avoiding a one-tick flicker.
        PENDING_REGLUES.add(new ReGlueBatch(context.level, List.copyOf(context.glues), List.copyOf(results)));
    }

    /** Called from ServerTickEvent.Post after Sable has synced new sub-levels to clients. */
    public static void processPending() {
        if (PENDING_REGLUES.isEmpty()) {
            return;
        }
        List<ReGlueBatch> batches = new ArrayList<>(PENDING_REGLUES);
        PENDING_REGLUES.clear();
        for (ReGlueBatch batch : batches) {
            for (FragileGlueEntity glue : batch.glues) {
                if (!glue.isRemoved()) {
                    glue.discard();
                }
            }
            FragileGlueManager.invalidate(batch.level);
            List<ResultRegion> activeResults = new ArrayList<>();
            for (ResultRegion result : batch.results) {
                if (result.subLevel.isRemoved()) {
                    continue;
                }
                addRegions(batch.level, result.box);
                activeResults.add(result);
            }
            FragileGlueManager.invalidate(batch.level);
            for (ResultRegion result : activeResults) {
                FragileGluePhysics.refresh(batch.level, result.box);
            }
        }
    }

    private static void addRegions(ServerLevel level, AABB box) {
        int maxRange = Math.max(1, (Integer) SimConfigService.INSTANCE.server().assembly.honeyGlueRange.get());
            int minX = (int) Math.floor(box.minX);
            int minY = (int) Math.floor(box.minY);
            int minZ = (int) Math.floor(box.minZ);
            int maxX = (int) Math.ceil(box.maxX) - 1;
            int maxY = (int) Math.ceil(box.maxY) - 1;
            int maxZ = (int) Math.ceil(box.maxZ) - 1;

            for (int x = minX; x <= maxX; x += maxRange) {
                for (int y = minY; y <= maxY; y += maxRange) {
                    for (int z = minZ; z <= maxZ; z += maxRange) {
                        AABB zone = new AABB(
                                x, y, z,
                                Math.min(x + maxRange - 1, maxX) + 1,
                                Math.min(y + maxRange - 1, maxY) + 1,
                                Math.min(z + maxRange - 1, maxZ) + 1);
                        FragileGlueEntity rebuilt = new FragileGlueEntity(level, zone);
                        level.addFreshEntity(rebuilt);
                    }
                }
            }
        }

    private static boolean intersectsAnyGlue(AABB box, List<FragileGlueEntity> glues) {
        for (FragileGlueEntity glue : glues) {
            if (!glue.isRemoved() && glue.getBoundingBox().intersects(box)) {
                return true;
            }
        }
        return false;
    }

    private static AABB boxOf(BoundingBox3ic bounds) {
        return new AABB(
                bounds.minX(), bounds.minY(), bounds.minZ(),
                bounds.maxX() + 1.0D, bounds.maxY() + 1.0D, bounds.maxZ() + 1.0D);
    }

    /** Mutable context shared by begin(), the Sable SplitListener and end(). */
    public static final class SplitContext {
        private final ServerSubLevel source;
        private final ServerLevel level;
        private final Set<UUID> beforeIds;
        private final List<FragileGlueEntity> glues;
        private final List<Fragment> fragments = new ArrayList<>();

        private SplitContext(ServerSubLevel source, ServerLevel level, Set<UUID> beforeIds,
                             List<FragileGlueEntity> glues) {
            this.source = source;
            this.level = level;
            this.beforeIds = beforeIds;
            this.glues = glues;
        }
    }

    private record Fragment(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, BlockPos anchor) {
        private AABB toBox() {
            return new AABB(minX, minY, minZ, maxX + 1.0D, maxY + 1.0D, maxZ + 1.0D);
        }
    }

    private record ResultRegion(ServerSubLevel subLevel, AABB box) {
    }

    private record ReGlueBatch(ServerLevel level, List<FragileGlueEntity> glues, List<ResultRegion> results) {
    }
}
