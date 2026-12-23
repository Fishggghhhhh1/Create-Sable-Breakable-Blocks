package com.mc123.fragileglue.client;

import com.mc123.fragileglue.FragileGlueEntity;
import com.mc123.fragileglue.FragileGlueColors;
import dev.simulated_team.simulated.content.entities.honey_glue.HoneyGlueMaxSizing;
import com.simibubi.create.AllKeys;
import com.simibubi.create.foundation.utility.CreateLang;
import com.simibubi.create.foundation.utility.RaycastHelper;
import dev.ryanhcode.sable.Sable;
import dev.ryanhcode.sable.sublevel.ClientSubLevel;
import dev.ryanhcode.sable.sublevel.SubLevel;
import dev.simulated_team.simulated.data.SimLang;
import com.mc123.fragileglue.FragileGlueMod;
import dev.simulated_team.simulated.index.SimSoundEvents;
import dev.simulated_team.simulated.index.SimSpecialTextures;
import dev.simulated_team.simulated.mixin.aabb.AABBMixin;
import com.mc123.fragileglue.network.FragileGlueChangeBoundsPacket;
import com.mc123.fragileglue.network.FragileGlueSpawnPacket;
import dev.simulated_team.simulated.service.SimConfigService;
import dev.simulated_team.simulated.util.SimColors;
import dev.simulated_team.simulated.util.SimDistUtil;
import dev.simulated_team.simulated.util.click_interactions.InteractCallback;
import foundry.veil.api.network.VeilPacketManager;
import java.util.List;
import java.util.Optional;
import net.createmod.catnip.data.Pair;
import net.createmod.catnip.outliner.Outliner;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.Vec3i;
import net.minecraft.core.Direction.AxisDirection;
import net.minecraft.core.component.DataComponentMap;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext.Block;
import net.minecraft.world.level.ClipContext.Fluid;

import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.HitResult.Type;
import net.minecraft.world.phys.shapes.CollisionContext;

public class FragileGlueClientHandler implements InteractCallback {
   private State currentState;
   private BlockPos selectedPos;
   private FragileGlueEntity hoveredGlue;
   private Direction hoveredFace;

   public FragileGlueClientHandler() {
      this.currentState = FragileGlueClientHandler.State.UNBOUND;
   }

   public boolean selectPos(BlockPos pos, Player player, ItemStack honeyGlueStack) {
      if (this.currentState == FragileGlueClientHandler.State.UNBOUND) {
         this.selectedPos = pos;
         this.currentState = FragileGlueClientHandler.State.BINDING;
         SimSoundEvents.HONEY_ADDED.playAt(player.level(), (Vec3i)this.selectedPos, 0.5F, 0.95F, false);
         player.level().playSound(player, this.selectedPos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.75F, 1.0F);
      } else {
         if (!this.checkBBValidity(player, honeyGlueStack, pos, false)) {
            return false;
         }

         VeilPacketManager.server().sendPacket(new CustomPacketPayload[]{new FragileGlueSpawnPacket(this.selectedPos, pos)});
         SimSoundEvents.HONEY_ADDED.playAt(player.level(), (Vec3i)pos, 0.5F, 0.95F, false);
         player.level().playSound(player, pos, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.75F, 1.0F);
         this.selectedPos = null;
         this.currentState = FragileGlueClientHandler.State.UNBOUND;
      }

      return true;
   }

   public InteractCallback.Result onUse(int modifiers, int action, KeyMapping rightKey) {
      if (action == 1) {
         Player player = SimDistUtil.getClientPlayer();
         InteractionHand hand = this.getFragileGlueHand(player);
         if (hand == null) {
            return InteractCallback.Result.empty();
         }

         if (player.isShiftKeyDown()) {
            this.clearAndSwing(player);
            return new InteractCallback.Result(true);
         }

         BlockHitResult bhr = this.getHitResult();
         if (AllKeys.altDown() && bhr.getType() == Type.MISS) {
            boolean success = this.selectPos(bhr.getBlockPos(), player, player.getItemInHand(hand));
            if (success) {
               player.swing(InteractionHand.MAIN_HAND);
               return new InteractCallback.Result(true);
            }

            return InteractCallback.Result.empty();
         }
      }

      return InteractCallback.super.onUse(modifiers, action, rightKey);
   }

   public InteractCallback.Result onAttack(int modifiers, int action, KeyMapping leftKey) {
      if (action == 1) {
         Player player = SimDistUtil.getClientPlayer();
         if (this.getFragileGlueHand(player) == null) {
            return InteractCallback.Result.empty();
         }

         if (this.hoveredGlue != null) {
            VeilPacketManager.server().sendPacket(new CustomPacketPayload[]{new FragileGlueChangeBoundsPacket(new AABB((double)0.0F, (double)0.0F, (double)0.0F, (double)0.0F, (double)0.0F, (double)0.0F), this.hoveredGlue.getUUID())});
            this.clearAndSwing(player);
            return new InteractCallback.Result(true);
         }
      }

      return InteractCallback.super.onAttack(modifiers, action, leftKey);
   }

   public InteractCallback.Result onScroll(double deltaX, double deltaY) {
      Player player = SimDistUtil.getClientPlayer();
      if (player == null) {
         return InteractCallback.Result.empty();
      } else {
         InteractionHand hand = this.getFragileGlueHand(player);
         if (hand != null && AllKeys.ctrlDown()) {
            if (this.currentState == FragileGlueClientHandler.State.UNBOUND && this.hoveredGlue != null) {
               this.hoveredGlue.updateClientBounds();
               AABB bb = this.hoveredGlue.getBoundingBox();
               ClientSubLevel clientSublevel = Sable.HELPER.getContainingClient(bb.getCenter());
               Vec3 eyePos = player.getEyePosition();
               if (clientSublevel != null) {
                  eyePos = clientSublevel.renderPose().transformPositionInverse(eyePos);
               }

               if (bb.contains(eyePos)) {
                  deltaY *= (double)-1.0F;
               }

               AABB newBounds = this.extendHoneyBB(bb, (int)deltaY);
               Pair<Boolean, String> pair = HoneyGlueMaxSizing.checkBounds(newBounds);
               if ((Boolean)pair.getFirst()) {
                  this.hoveredGlue.setBounds(newBounds);
                  VeilPacketManager.server().sendPacket(new CustomPacketPayload[]{new FragileGlueChangeBoundsPacket(newBounds, this.hoveredGlue.getUUID())});
               } else {
                  String var10000 = (String)pair.getSecond();
                  SimLang.text(var10000 + getDimensionalText(bb)).color(SimColors.NUH_UH_RED).sendStatus(player);
               }
            }

            return new InteractCallback.Result(true);
         } else {
            return InteractCallback.Result.empty();
         }
      }
   }

   public void clientTick(Level level, LocalPlayer player) {
      InteractionHand hand = this.getFragileGlueHand(player);
      if (hand == null) {
         this.hoveredGlue = null;
         this.selectedPos = null;
         this.currentState = FragileGlueClientHandler.State.UNBOUND;
      } else {
         BlockHitResult bhr = this.getHitResult();
      this.renderSelection(bhr, player.isShiftKeyDown() ? FragileGlueColors.DISCARD_GREEN : FragileGlueColors.ACTIVE_GREEN);
         this.updateHovered();
         this.renderHoneyGlue();
         this.checkBBValidity(player, player.getItemInHand(hand), bhr.getBlockPos(), AllKeys.altDown() || bhr.getType() != Type.MISS);
      }
   }

   private void renderSelection(BlockHitResult bhr, int color) {
      if (AllKeys.altDown() && !AllKeys.shiftDown() && this.currentState == FragileGlueClientHandler.State.UNBOUND) {
         Outliner.getInstance().showAABB("FragileGlue", new AABB(bhr.getBlockPos())).colored(color).withFaceTexture(SimSpecialTextures.HONEY_GLUE).disableLineNormals().lineWidth(0.0625F);
      } else if ((AllKeys.altDown() || bhr.getType() != Type.MISS) && this.currentState == FragileGlueClientHandler.State.BINDING) {
         if (Sable.HELPER.getContainingClient(bhr.getBlockPos()) != Sable.HELPER.getContainingClient(this.selectedPos)) {
            return;
         }

         Outliner.getInstance().showAABB("FragileGlue", AABB.encapsulatingFullBlocks(bhr.getBlockPos(), this.selectedPos)).colored(color).withFaceTexture(SimSpecialTextures.HONEY_GLUE).disableLineNormals().lineWidth(0.0625F);
      }

   }

   public void updateHovered() {
      Player player = SimDistUtil.getClientPlayer();
      Vec3 baseOrigin = player.getEyePosition();
      Vec3 baseTarget = RaycastHelper.getTraceTarget(player, player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE) * (double)5.0F, baseOrigin);
      FragileGlueEntity closestGlue = null;
      double distance = Double.MAX_VALUE;
      Direction closestDir = null;

      for(FragileGlueEntity entity : getFragileGlues(player)) {
         AABB toClip = entity.getBoundingBox();
         SubLevel subLevel = Sable.HELPER.getContainingClient(toClip.getCenter());
         Vec3 subLevelOrigin = baseOrigin;
         Vec3 subLevelTarget = baseTarget;
         if (subLevel != null) {
            subLevelOrigin = subLevel.logicalPose().transformPositionInverse(baseOrigin);
            subLevelTarget = subLevel.logicalPose().transformPositionInverse(baseTarget);
         }

         boolean contains = toClip.contains(subLevelOrigin);
         Optional<Vec3> clip;
         if (contains) {
            clip = toClip.clip(subLevelTarget, subLevelOrigin);
         } else {
            clip = toClip.clip(subLevelOrigin, subLevelTarget);
         }

         if (clip.isPresent()) {
            double hitDist = ((Vec3)clip.get()).distanceToSqr(subLevelOrigin);
            if (hitDist < distance) {
               distance = hitDist;
               closestGlue = entity;
               closestDir = this.getDirectionFromAABBClip(toClip, subLevelOrigin, subLevelTarget, contains);
            }
         }
      }

      this.hoveredFace = closestDir;
      this.hoveredGlue = closestGlue;
   }

   private void renderHoneyGlue() {
      if (this.currentState == FragileGlueClientHandler.State.UNBOUND) {
         for(FragileGlueEntity entity : getFragileGlues(SimDistUtil.getClientPlayer())) {
            if (entity != this.hoveredGlue) {
               Outliner.getInstance().showAABB("FragileGluePassive" + String.valueOf(entity), entity.getBoundingBox()).colored(FragileGlueColors.PASSIVE_GREEN).disableLineNormals().lineWidth(0.015625F);
            }
         }

         if (this.hoveredGlue != null) {
             Outliner.getInstance().chaseAABB("FragileGlueActive" + this.hoveredGlue.getId(), this.hoveredGlue.getBoundingBox()).colored(FragileGlueColors.ACTIVE_GREEN).withFaceTexture(SimSpecialTextures.HONEY_GLUE).highlightFace(this.hoveredFace).disableLineNormals().lineWidth(0.0625F);
         }
      }

   }

   private boolean checkBBValidity(Player player, ItemStack honeyGlueStack, BlockPos hoveredPos, boolean showText) {
      int color = FragileGlueColors.ACTIVE_GREEN;
      if (this.currentState == FragileGlueClientHandler.State.BINDING) {
         String key = "super_glue.click_to_confirm";
         DataComponentMap components = honeyGlueStack.getComponents();
         AABB bb = AABB.encapsulatingFullBlocks(this.selectedPos, hoveredPos);
         boolean showDimensions = true;
         if (HoneyGlueMaxSizing.checkBBMax(bb)) {
            key = "super_glue.too_far";
            color = FragileGlueColors.DISCARD_GREEN;
         } else if (!components.has(DataComponents.MAX_DAMAGE)) {
            key = "super_glue.not_enough";
            showDimensions = false;
            color = FragileGlueColors.DISCARD_GREEN;
         } else if (player.isShiftKeyDown()) {
            key = "super_glue.click_to_discard";
            showDimensions = false;
            color = FragileGlueColors.DISCARD_GREEN;
         }

         if (showText) {
            String dimensions = getDimensionalText(bb);
            CreateLang.translate(key, new Object[0]).text(showDimensions ? dimensions : ".").color(color).sendStatus(player);
         }
      }

      return color == FragileGlueColors.ACTIVE_GREEN;
   }

   public BlockHitResult getHitResult() {
      Player player = SimDistUtil.getClientPlayer();
      Level level = player.level();
      ClipContext clipContext = new ClipContext(player.getEyePosition(), player.getEyePosition().add(player.getViewVector(SimDistUtil.getPartialTick()).scale(player.getAttributeValue(Attributes.BLOCK_INTERACTION_RANGE))), Block.COLLIDER, Fluid.NONE, CollisionContext.empty());
      return level.clip(clipContext);
   }

   public Direction getDirectionFromAABBClip(AABB aabb, Vec3 origin, Vec3 end, boolean inside) {
      if (inside) {
         Vec3 temp = origin;
         origin = end;
         end = temp;
      }

      double d = end.x - origin.x;
      double e = end.y - origin.y;
      double f = end.z - origin.z;
      return AABBMixin.invokeGetDirection(aabb, origin, new double[]{(double)1.0F}, (Direction)null, d, e, f);
   }

   public AABB extendHoneyBB(AABB bb, int delta) {
      if (this.hoveredFace == null) {
         return bb;
      } else {
         int x = this.hoveredFace.getStepX() * delta;
         int y = this.hoveredFace.getStepY() * delta;
         int z = this.hoveredFace.getStepZ() * delta;
         Direction.AxisDirection axisDirection = this.hoveredFace.getAxisDirection();
         if (axisDirection == AxisDirection.NEGATIVE) {
            bb = bb.move((double)(-x), (double)(-y), (double)(-z));
         }

         double maxX = Math.max(bb.maxX - (double)(x * axisDirection.getStep()), bb.minX);
         double maxY = Math.max(bb.maxY - (double)(y * axisDirection.getStep()), bb.minY);
         double maxZ = Math.max(bb.maxZ - (double)(z * axisDirection.getStep()), bb.minZ);
         return new AABB(bb.minX, bb.minY, bb.minZ, maxX, maxY, maxZ);
      }
   }

   private static String getDimensionalText(AABB bb) {
      return "";
   }

   private static List<FragileGlueEntity> getFragileGlues(Player player) {
      return player.level().getEntitiesOfClass(FragileGlueEntity.class,
              player.getBoundingBox().inflate((double)(Integer)SimConfigService.INSTANCE.server().assembly.honeyGlueRange.get()),
              (e) -> true);
   }

   public InteractionHand getFragileGlueHand(Player player) {
      return player.getItemInHand(InteractionHand.MAIN_HAND).is(FragileGlueMod.FRAGILE_GLUE.get()) ? InteractionHand.MAIN_HAND : (player.getItemInHand(InteractionHand.OFF_HAND).is(FragileGlueMod.FRAGILE_GLUE.get()) ? InteractionHand.OFF_HAND : null);
   }

   private void clearAndSwing(Player player) {
      this.selectedPos = null;
      this.currentState = FragileGlueClientHandler.State.UNBOUND;
      player.swing(InteractionHand.MAIN_HAND);
   }

   public static enum State {
      UNBOUND,
      BINDING;

      // $FF: synthetic method
      private static State[] $values() {
         return new State[]{UNBOUND, BINDING};
      }
   }
}
