package com.mc123.fragileglue.network;

import com.mc123.fragileglue.FragileGlueEntity;
import com.mc123.fragileglue.FragileGlueMod;
import com.mc123.fragileglue.FragileGluePhysics;
import dev.simulated_team.simulated.content.entities.honey_glue.HoneyGlueMaxSizing;
import dev.simulated_team.simulated.index.SimSoundEvents;
import foundry.veil.api.network.handler.ServerPacketContext;
import net.createmod.catnip.data.Pair;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.Entity.RemovalReason;
import net.minecraft.world.phys.AABB;

import java.util.UUID;

public record FragileGlueChangeBoundsPacket(AABB bounds, UUID glueId) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<FragileGlueChangeBoundsPacket> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FragileGlueMod.MODID, "fragile_glue_change_bounds"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FragileGlueChangeBoundsPacket> CODEC =
            StreamCodec.of(FragileGlueChangeBoundsPacket::writeToBuf, FragileGlueChangeBoundsPacket::readFromBuf);

    public static void writeToBuf(RegistryFriendlyByteBuf buf, FragileGlueChangeBoundsPacket packet) {
        FragileGlueSyncBoundsPacket.writeAABB(buf, packet.bounds());
        buf.writeUUID(packet.glueId());
    }

    public static FragileGlueChangeBoundsPacket readFromBuf(RegistryFriendlyByteBuf buf) {
        AABB bounds = FragileGlueSyncBoundsPacket.readAABB(buf);
        return new FragileGlueChangeBoundsPacket(bounds, buf.readUUID());
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void handle(ServerPacketContext context) {
        ServerLevel level = (ServerLevel) context.level();
        Entity target = level.getEntity(this.glueId);
        if (!(target instanceof FragileGlueEntity glue)) {
            return;
        }

        AABB oldBounds = glue.getBoundingBox();
        Pair<Boolean, String> validity = HoneyGlueMaxSizing.checkBounds(this.bounds);
        if (!validity.getFirst()) {
            SimSoundEvents.HONEY_ADDED.play(level, null, glue.getBoundingBox().getCenter(), 0.5F, 0.5F);
            glue.spawnParticles(0.0D, true);
            glue.remove(RemovalReason.KILLED);
            FragileGluePhysics.refresh(level, oldBounds);
        } else {
            glue.setBoundsAndSync(this.bounds, context.player());
            glue.spawnParticles(0.0D, true);
        }
    }
}
