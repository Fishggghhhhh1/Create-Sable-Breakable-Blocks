package com.mc123.fragileglue.network;

import com.mc123.fragileglue.FragileGlueEntity;
import com.mc123.fragileglue.FragileGlueMod;
import dev.simulated_team.simulated.content.entities.honey_glue.HoneyGlueMaxSizing;
import dev.simulated_team.simulated.index.SimSoundEvents;
import foundry.veil.api.network.handler.ServerPacketContext;
import net.createmod.catnip.data.Pair;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.stats.Stats;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;

public record FragileGlueSpawnPacket(BlockPos from, BlockPos to) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<FragileGlueSpawnPacket> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FragileGlueMod.MODID, "fragile_glue_spawn"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FragileGlueSpawnPacket> CODEC =
            StreamCodec.of(FragileGlueSpawnPacket::writeToBuf, FragileGlueSpawnPacket::readFromBuf);

    public static void writeToBuf(RegistryFriendlyByteBuf buf, FragileGlueSpawnPacket packet) {
        buf.writeBlockPos(packet.from());
        buf.writeBlockPos(packet.to());
    }

    public static FragileGlueSpawnPacket readFromBuf(RegistryFriendlyByteBuf buf) {
        return new FragileGlueSpawnPacket(buf.readBlockPos(), buf.readBlockPos());
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static InteractionHand getGlueHand(ServerPlayer player) {
        if (player.getItemInHand(InteractionHand.MAIN_HAND).is(FragileGlueMod.FRAGILE_GLUE.get())) {
            return InteractionHand.MAIN_HAND;
        }
        if (player.getItemInHand(InteractionHand.OFF_HAND).is(FragileGlueMod.FRAGILE_GLUE.get())) {
            return InteractionHand.OFF_HAND;
        }
        return null;
    }

    public void handle(ServerPacketContext context) {
        ServerPlayer player = context.player();
        InteractionHand hand = getGlueHand(player);
        if (hand == null) {
            return;
        }

        AABB newBounds = AABB.encapsulatingFullBlocks(this.from, this.to);
        Pair<Boolean, String> validity = HoneyGlueMaxSizing.checkBounds(newBounds);
        if (!validity.getFirst()) {
            return;
        }

        ServerLevel level = (ServerLevel) context.level();
        level.playSound(player, this.to, SimSoundEvents.HONEY_ADDED.event(), SoundSource.BLOCKS, 0.5F, 0.95F);
        level.playSound(player, this.to, SoundEvents.ITEM_FRAME_ADD_ITEM, SoundSource.BLOCKS, 0.75F, 1.0F);

        ItemStack stack = player.getItemInHand(hand);
        stack.hurtAndBreak(1, level, player, item -> {
        });

        FragileGlueEntity entity = new FragileGlueEntity(level, newBounds);
        if (level.addFreshEntity(entity)) {
            entity.spawnParticles(0.0D, true);
            entity.rebuildCoveredPhysics();
            player.awardStat(Stats.ITEM_USED.get(stack.getItem()));
        }
    }
}
