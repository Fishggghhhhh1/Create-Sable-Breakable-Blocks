package com.mc123.fragileglue;

import com.mc123.fragileglue.network.FragileGlueSyncBoundsPacket;
import foundry.veil.api.network.VeilPacketManager;
import net.createmod.catnip.math.VecHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Direction.AxisDirection;
import net.minecraft.core.particles.ItemParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Rotation;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.entity.IEntityWithComplexSpawn;

/**
 * A selectable rectangular region, cloned from Simulated's HoneyGlueEntity behaviour.
 * It is completely separate from Simulated's HoneyGlueEntity so it never acts as a
 * structure-assembly glue; its only gameplay effect is Fragile Glue's collision callback.
 */
public class FragileGlueEntity extends Entity implements IEntityWithComplexSpawn {
    public BlockPos blockMin;
    public BlockPos blockMax;

    public FragileGlueEntity(EntityType<? extends FragileGlueEntity> type, Level level) {
        super(type, level);
        this.blockMin = null;
        this.blockMax = null;
        this.noPhysics = true;
    }

    public FragileGlueEntity(Level level, AABB bounds) {
        this(FragileGlueMod.FRAGILE_GLUE_ENTITY.get(), level);
        this.setBoundingBox(bounds);
        this.resetPositionToBounds();
        this.setBounds(bounds);
    }

    @Override
    protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
    }

    @Override
    public void onAddedToLevel() {
        FragileGlueManager.invalidate(this.level());
        super.onAddedToLevel();
    }

    @Override
    public void onRemovedFromLevel() {
        FragileGlueManager.invalidate(this.level());
        super.onRemovedFromLevel();
    }

    @Override
    public void remove(RemovalReason reason) {
        FragileGlueManager.invalidate(this.level());
        super.remove(reason);
    }

    @Override
    public void tick() {
        this.xRotO = this.getXRot();
        this.yRotO = this.getYRot();
        this.walkDistO = this.walkDist;
        this.xo = this.getX();
        this.yo = this.getY();
        this.zo = this.getZ();
        if (this.level().isClientSide) {
            this.updateClientBounds();
        } else if (this.getBoundingBox().getXsize() < 0.9D
                || this.getBoundingBox().getYsize() < 0.9D
                || this.getBoundingBox().getZsize() < 0.9D) {
            AABB old = this.getBoundingBox();
            this.discard();
            if (this.level() instanceof ServerLevel serverLevel) {
                FragileGluePhysics.refresh(serverLevel, old);
            }
        }
    }

    public void updateClientBounds() {
        if (this.blockMin != null && this.blockMax != null) {
            this.setBoundingBox(new AABB(Vec3.atLowerCornerOf(this.blockMin), Vec3.atLowerCornerOf(this.blockMax)));
        }
    }

    public void resetPositionToBounds() {
        AABB bb = this.getBoundingBox();
        this.setPosRaw(bb.getCenter().x, bb.minY, bb.getCenter().z);
    }

    public void spawnParticles(double radius, boolean alongEdgesOnly) {
        if (!(this.level() instanceof ServerLevel serverLevel)) {
            return;
        }
        AABB bb = this.getBoundingBox();
        ItemParticleOption particle = new ItemParticleOption(
                ParticleTypes.ITEM, new ItemStack(FragileGlueMod.FRAGILE_GLUE.get()));
        int count = alongEdgesOnly ? 28 : Math.max(8, Math.min(64, (int) (2 * (bb.getXsize() * bb.getYsize()))));
        for (int i = 0; i < count; i++) {
            double t = (i + 0.5D) / count;
            double x;
            double y;
            double z;
            if (alongEdgesOnly) {
                double p = t * 4.0D;
                if (p < 1.0D) {
                    x = bb.minX + t * 4.0D * bb.getXsize();
                    y = bb.minY;
                    z = bb.minZ;
                } else if (p < 2.0D) {
                    x = bb.maxX;
                    y = bb.minY + (p - 1.0D) * bb.getYsize();
                    z = bb.minZ;
                } else if (p < 3.0D) {
                    x = bb.maxX;
                    y = bb.maxY;
                    z = bb.minZ + (p - 2.0D) * bb.getZsize();
                } else {
                    x = bb.minX + (p - 3.0D) * bb.getXsize();
                    y = bb.minY;
                    z = bb.maxZ;
                }
            } else {
                x = bb.minX + (t * 3.0D % 1.0D) * bb.getXsize();
                y = bb.minY + (t * 7.0D % 1.0D) * bb.getYsize();
                z = bb.minZ + (t * 5.0D % 1.0D) * bb.getZsize();
            }
            serverLevel.sendParticles(particle, x, y, z, 1, 0.0D, 0.0D, 0.0D, 0.0D);
        }
    }

    @Override
    protected boolean repositionEntityAfterLoad() {
        return false;
    }

    @Override
    public float rotate(Rotation transformRotation) {
        AABB bb = this.getBoundingBox().move(this.position().scale(-1.0D));
        if (transformRotation == Rotation.CLOCKWISE_90 || transformRotation == Rotation.COUNTERCLOCKWISE_90) {
            this.setBoundsAndSync(
                    new AABB(bb.minZ, bb.minY, bb.minX, bb.maxZ, bb.maxY, bb.maxX).move(this.position()),
                    null);
        }
        return super.rotate(transformRotation);
    }

    @Override
    public void setPos(double x, double y, double z) {
        AABB bb = this.getBoundingBox();
        this.setPosRaw(x, y, z);
        Vec3 center = bb.getCenter();
        this.setBoundingBox(bb.move(-center.x, -bb.minY, -center.z).move(x, y, z));
        FragileGlueManager.invalidate(this.level());
    }

    @Override
    public void addAdditionalSaveData(CompoundTag compound) {
        Vec3 position = this.position();
        AABB savedBounds = this.getBoundingBox().move(position.scale(-1.0D));
        compound.put("From", VecHelper.writeNBT(new Vec3(savedBounds.minX, savedBounds.minY, savedBounds.minZ)));
        compound.put("To", VecHelper.writeNBT(new Vec3(savedBounds.maxX, savedBounds.maxY, savedBounds.maxZ)));
        if (!compound.contains("Pos")) {
            compound.put("Pos", VecHelper.writeNBT(position));
        }
    }

    @Override
    public void readAdditionalSaveData(CompoundTag compound) {
        Vec3 pos = VecHelper.readNBT(compound.getList("Pos", 6));
        Vec3 from = VecHelper.readNBT(compound.getList("From", 6));
        Vec3 to = VecHelper.readNBT(compound.getList("To", 6));
        AABB bb = new AABB(from, to).move(pos);
        // Never rebuild Rapier colliders while entities are being loaded. This method runs
        // inside Sable's sub-level plot load/chunk-holder setup; calling addChunk there makes
        // the native Rapier scene throw an uncaught C++ exception. The normal chunk-section
        // upload path applies the glue-aware colliders after the plot is fully loaded.
        this.setBounds(bb);
        if (!this.level().isClientSide) {
            this.syncBounds(null);
        }
    }

    @Override
    public void writeSpawnData(RegistryFriendlyByteBuf buf) {
        this.writeBounds(buf, this.getBoundingBox());
    }

    @Override
    public void readSpawnData(RegistryFriendlyByteBuf buf) {
        AABB bounds = new AABB(
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble());
        this.setBounds(bounds);
    }

    @Override
    public void thunderHit(ServerLevel serverLevel, LightningBolt lightningBolt) {
    }

    @Override
    public double getEyeY() {
        return 0.0D;
    }

    public void setBoundsAndSync(AABB bounds, Player player) {
        Level level = this.level();
        if (!level.isClientSide) {
            AABB old = this.getBoundingBox();
            boolean hadArea = old.getXsize() >= 0.9D && old.getYsize() >= 0.9D && old.getZsize() >= 0.9D;
            this.setBounds(bounds);
            this.syncBounds(player);
            if (level instanceof ServerLevel serverLevel) {
                if (hadArea) {
                    FragileGluePhysics.refreshUnion(serverLevel, old, bounds);
                } else {
                    FragileGluePhysics.refresh(serverLevel, bounds);
                }
            }
        }
    }

    public void syncBounds(Player player) {
        VeilPacketManager.tracking(this).sendPacket(new CustomPacketPayload[]{
                new FragileGlueSyncBoundsPacket(
                        this.getBoundingBox(), this.getId(), player != null ? player.getUUID() : null)
        });
    }

    public void setBounds(AABB bounds) {
        this.setBoundingBox(bounds);
        this.resetPositionToBounds();
        this.blockMin = BlockPos.containing(bounds.getMinPosition());
        this.blockMax = BlockPos.containing(bounds.getMaxPosition());
        FragileGlueManager.invalidate(this.level());
    }

    /** Called once the server has added a freshly spawned region to the level. */
    public void rebuildCoveredPhysics() {
        if (this.level() instanceof ServerLevel serverLevel) {
            FragileGluePhysics.refresh(serverLevel, this.getBoundingBox());
        }
    }

    @Override
    public void move(MoverType type, Vec3 pos) {
        if (!this.level().isClientSide && this.isAlive() && pos.lengthSqr() > 0.0D) {
            AABB old = this.getBoundingBox();
            this.discard();
            if (this.level() instanceof ServerLevel serverLevel) {
                FragileGluePhysics.refresh(serverLevel, old);
            }
        }
    }

    @Override
    public InteractionResult interact(Player player, InteractionHand hand) {
        return InteractionResult.PASS;
    }

    @Override
    public void refreshDimensions() {
    }

    @Override
    public boolean hurt(DamageSource source, float amount) {
        return false;
    }

    @Override
    public boolean ignoreExplosion(Explosion explosion) {
        return true;
    }

    @Override
    public boolean isIgnoringBlockTriggers() {
        return true;
    }

    public boolean contains(BlockPos pos) {
        AABB box = this.getBoundingBox();
        double x = pos.getX() + 0.5D;
        double y = pos.getY() + 0.5D;
        double z = pos.getZ() + 0.5D;
        return x >= box.minX && x < box.maxX
                && y >= box.minY && y < box.maxY
                && z >= box.minZ && z < box.maxZ;
    }

    @Override
    public PushReaction getPistonPushReaction() {
        return PushReaction.IGNORE;
    }

    private void writeBounds(RegistryFriendlyByteBuf buf, AABB bounds) {
        buf.writeDouble(bounds.minX);
        buf.writeDouble(bounds.minY);
        buf.writeDouble(bounds.minZ);
        buf.writeDouble(bounds.maxX);
        buf.writeDouble(bounds.maxY);
        buf.writeDouble(bounds.maxZ);
    }
}
