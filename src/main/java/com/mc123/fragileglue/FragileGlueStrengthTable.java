package com.mc123.fragileglue;

import it.unimi.dsi.fastutil.objects.Reference2DoubleMap;
import it.unimi.dsi.fastutil.objects.Reference2DoubleOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimplePreparableReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.event.AddReloadListenerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;

import java.util.concurrent.ConcurrentHashMap;

/**
 * Precomputed block-strength lookup table.
 *
 * <p>The collision callback used to call {@code state.getDestroySpeed(level, pos)} and
 * compute a square root for every physical contact. Block hardness is a static property of
 * the registered {@link BlockState} ({@code BlockStateBase#getDestroySpeed} just returns its
 * cached {@code destroySpeed} field), so the required impact velocity is computed once per
 * state, stored in a reference-identity table, and only looked up during collisions.</p>
 *
 * <p>The table is rebuilt during common setup (loading screen), on server resource/datapack
 * reloads, on client resource-pack reloads, and when a server has finished starting. It is
 * swapped atomically, so reads from collision callbacks need no locking.</p>
 */
public final class FragileGlueStrengthTable {
    private static volatile Reference2DoubleMap<BlockState> TABLE = emptyTable();
    /**
     * Thread-safe overlay for states that were registered or first seen after the last full
     * rebuild. A missing lookup is recomputed and cached here; it never throws or aborts the
     * collision callback.
     */
    private static final ConcurrentHashMap<BlockState, Double> MISSING_CACHE = new ConcurrentHashMap<>();

    private FragileGlueStrengthTable() {
    }

    private static Reference2DoubleMap<BlockState> emptyTable() {
        Reference2DoubleOpenHashMap<BlockState> map = new Reference2DoubleOpenHashMap<>();
        map.defaultReturnValue(Double.NaN);
        return map;
    }

    /** FMLCommonSetupEvent listener. */
    public static void onCommonSetup(FMLCommonSetupEvent event) {
        event.enqueueWork(FragileGlueStrengthTable::rebuild);
    }

    /** NeoForge event bus listener for server resource / datapack reloads. */
    public static void onAddReloadListener(AddReloadListenerEvent event) {
        event.addListener(createReloadListener());
    }

    /** NeoForge event bus listener after the world loading screen finishes. */
    public static void onServerStarted(ServerStartedEvent event) {
        rebuild();
    }

    public static ReloadListener createReloadListener() {
        return new ReloadListener();
    }

    /** Rebuilds the whole state -> required impact velocity table and publishes it atomically. */
    public static void rebuild() {
        long start = System.nanoTime();
        Reference2DoubleOpenHashMap<BlockState> table = new Reference2DoubleOpenHashMap<>(8192);
        table.defaultReturnValue(Double.NaN);
        int count = 0;
        for (Block block : BuiltInRegistries.BLOCK) {
            for (BlockState state : block.getStateDefinition().getPossibleStates()) {
                table.put(state, FragileGlueCollisionCallback.requiredImpactVelocity(
                        state.getDestroySpeed(null, BlockPos.ZERO)));
                count++;
            }
        }
        TABLE = table;
        MISSING_CACHE.clear();
        FragileGlueMod.LOGGER.info("Rebuilt Fragile Glue strength table: {} block states in {} ms",
                count, (System.nanoTime() - start) / 1_000_000L);
    }

    /**
     * O(1) identity-table lookup used by collision callbacks. If a state has no entry
     * (for example a state registered after the last rebuild), its requirement is computed
     * directly from the current block state, stored in the missing-entry cache, and returned.
     * A missing lookup must never throw or stop the collision callback.
     */
    public static double requiredImpactVelocity(BlockState state) {
        double required = TABLE.getDouble(state);
        if (!Double.isNaN(required)) {
            return required;
        }
        Double cached = MISSING_CACHE.get(state);
        if (cached != null) {
            return cached;
        }
        double computed = FragileGlueCollisionCallback.requiredImpactVelocity(
                state.getDestroySpeed(null, BlockPos.ZERO));
        Double previous = MISSING_CACHE.putIfAbsent(state, computed);
        FragileGlueDiagnostics.serverWarn(
                "缺失强度表项：方块状态=%s，重算需求撞击速度=%s", state, computed);
        return previous != null ? previous : computed;
    }

    public static final class ReloadListener extends SimplePreparableReloadListener<Void> {
        @Override
        protected Void prepare(ResourceManager resourceManager, ProfilerFiller profiler) {
            return null;
        }

        @Override
        protected void apply(Void ignored, ResourceManager resourceManager, ProfilerFiller profiler) {
            rebuild();
        }

        @Override
        public String getName() {
            return "fragileglue_strength_table";
        }
    }
}
