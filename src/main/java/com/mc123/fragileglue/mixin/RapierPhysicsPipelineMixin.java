package com.mc123.fragileglue.mixin;

import com.mc123.fragileglue.FragileGlueEntity;
import com.mc123.fragileglue.FragileGlueDeferredSections;
import com.mc123.fragileglue.FragileGlueManager;
import com.mc123.fragileglue.FragileGluePhysics;
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem;
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer;
import dev.ryanhcode.sable.physics.chunk.VoxelNeighborhoodState;
import dev.ryanhcode.sable.physics.impl.rapier.Rapier3D;
import dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsPipeline;
import dev.ryanhcode.sable.physics.impl.rapier.RapierPhysicsScene;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderBakery;
import dev.ryanhcode.sable.physics.impl.rapier.collider.RapierVoxelColliderData;
import dev.ryanhcode.sable.sublevel.ServerSubLevel;
import dev.ryanhcode.sable.sublevel.plot.LevelPlot;
import dev.ryanhcode.sable.util.LevelAccelerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import org.spongepowered.asm.mixin.Final;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import java.util.List;

/**
 * Rebuilds Sable's Rapier chunk cells with Fragile Glue-aware voxel states and collider IDs.
 *
 * <p>Sable's collider cache is keyed only by BlockState, but Fragile Glue coverage depends
 * on position. These two HEAD injections mirror Sable 2.0.6's original section upload and
 * block update loops, calling FragileGluePhysics for each position. The rest of the Rapier
 * pipeline is untouched.</p>
 */
@Mixin(RapierPhysicsPipeline.class)
public abstract class RapierPhysicsPipelineMixin {
    @Shadow
    @Final
    private ServerLevel level;

    @Shadow
    @Final
    private LevelAccelerator accelerator;

    @Shadow
    @Final
    private RapierVoxelColliderBakery colliderBakery;

    @Shadow
    private RapierPhysicsScene scene;

    @Inject(method = "handleChunkSectionAddition", at = @At("HEAD"), cancellable = true)
    private void fragileglue$uploadChunkSection(
            LevelChunkSection section,
            int x,
            int y,
            int z,
            boolean uploadDataIfGlobal,
            CallbackInfo ci
    ) {
        this.accelerator.clearCache();
        int[] array = new int[4096];
        SectionPos sectionPos = SectionPos.of(x, y, z);
        FragileGlueManager.Snapshot glueSnapshot = FragileGlueManager.snapshot(this.level);
        List<FragileGlueEntity> sectionGlues = glueSnapshot.cellsForSection(x, y, z);

        if (!section.hasOnlyAir()) {
            LevelChunk chunk = this.accelerator.getChunk(x, z);
            for (int bx = 0; bx < 16; ++bx) {
                for (int bz = 0; bz < 16; ++bz) {
                    for (int by = 0; by < 16; ++by) {
                        BlockPos globalPos = new BlockPos(bx, by, bz).offset(
                                sectionPos.minBlockX(), sectionPos.minBlockY(), sectionPos.minBlockZ());
                        BlockState blockState = this.accelerator.getBlockState(globalPos);
                        boolean covered = FragileGlueManager.covers(sectionGlues, globalPos);
                        VoxelNeighborhoodState state = FragileGluePhysics.stateFor(
                                this.accelerator, globalPos, chunk, blockState, covered);
                        RapierVoxelColliderData colliderData = FragileGluePhysics.colliderFor(
                                this.colliderBakery, blockState, globalPos, covered);
                        int index = bx + (bz << 4) + (by << 8);
                        int colliderValue = colliderData == null ? 0 : colliderData.handle() + 1;
                        array[index] = state.byteRepresentation() | colliderValue << 16;
                    }
                }
            }
        }

        LevelPlot plot = SubLevelContainer.getContainer(this.level).getPlot(x, z);
        boolean global = plot == null;
        int id = -1;
        if (plot != null && uploadDataIfGlobal) {
            id = Rapier3D.getID((ServerSubLevel) plot.getSubLevel());
        }
        FragileGluePhysics.addChunk(this.scene, x, y, z, array, global, id);
        ci.cancel();
    }

    @Inject(method = "handleBlockChange", at = @At("HEAD"), cancellable = true)
    private void fragileglue$updateBlockChange(
            SectionPos sectionPos,
            LevelChunkSection chunk,
            int x,
            int y,
            int z,
            BlockState oldState,
            BlockState newState,
            CallbackInfo ci
    ) {
        x = (sectionPos.x() << 4) + x;
        y = (sectionPos.y() << 4) + y;
        z = (sectionPos.z() << 4) + z;
        BlockPos globalBlockPos = new BlockPos(x, y, z);
        if (SubLevelPhysicsSystem.IN_PHYSICS_STEP) {
            // Sable's TNT/natural fragile callbacks mutate blocks from inside the native
            // Rapier step. Never bake a collider (original or glue-aware) in that window;
            // rebuild the affected sections once the tick's physics step has returned.
            FragileGlueDeferredSections.queue(this.level, globalBlockPos);
            ci.cancel();
            return;
        }
        FragileGlueManager.Snapshot glueSnapshot = FragileGlueManager.snapshot(this.level);

        for (Direction dir : Direction.values()) {
            BlockPos pos = globalBlockPos.relative(dir);
            BlockState neighborState = this.level.getBlockState(pos);
            boolean covered = glueSnapshot.covers(pos);
            VoxelNeighborhoodState state = FragileGluePhysics.stateFor(
                    this.accelerator, pos, null, neighborState, covered);
            RapierVoxelColliderData colliderData = FragileGluePhysics.colliderFor(
                    this.colliderBakery, neighborState, pos, covered);
            int colliderValue = colliderData == null ? 0 : colliderData.handle() + 1;
            FragileGluePhysics.changeBlock(
                    this.scene, pos.getX(), pos.getY(), pos.getZ(),
                    state.byteRepresentation() | colliderValue << 16);
        }

        boolean covered = glueSnapshot.covers(globalBlockPos);
        VoxelNeighborhoodState state = FragileGluePhysics.stateFor(
                this.accelerator, globalBlockPos, null, newState, covered);
        RapierVoxelColliderData colliderData = FragileGluePhysics.colliderFor(
                this.colliderBakery, newState, globalBlockPos, covered);
        int colliderValue = colliderData == null ? 0 : colliderData.handle() + 1;
        FragileGluePhysics.changeBlock(
                this.scene, x, y, z,
                state.byteRepresentation() | colliderValue << 16);
        ci.cancel();
    }
}
