package com.mc123.fragileglue.network;

import com.mc123.fragileglue.FragileGlueEntity;
import com.mc123.fragileglue.FragileGlueDiagnostics;
import com.mc123.fragileglue.FragileGlueMod;
import foundry.veil.api.network.handler.ClientPacketContext;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;

import java.util.UUID;

public record FragileGlueSyncBoundsPacket(AABB bounds, int glueEntityId, UUID excludedPlayer) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<FragileGlueSyncBoundsPacket> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(FragileGlueMod.MODID, "fragile_glue_sync_bounds"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FragileGlueSyncBoundsPacket> CODEC =
            StreamCodec.of(FragileGlueSyncBoundsPacket::writeToBuf, FragileGlueSyncBoundsPacket::readFromBuf);

    public static void writeToBuf(RegistryFriendlyByteBuf buf, FragileGlueSyncBoundsPacket packet) {
        writeAABB(buf, packet.bounds());
        buf.writeVarInt(packet.glueEntityId());
        buf.writeBoolean(packet.excludedPlayer() != null);
        if (packet.excludedPlayer() != null) {
            buf.writeUUID(packet.excludedPlayer());
        }
    }

    public static FragileGlueSyncBoundsPacket readFromBuf(RegistryFriendlyByteBuf buf) {
        AABB bounds = readAABB(buf);
        int entityId = buf.readVarInt();
        UUID excluded = buf.readBoolean() ? buf.readUUID() : null;
        return new FragileGlueSyncBoundsPacket(bounds, entityId, excluded);
    }

    public static void writeAABB(RegistryFriendlyByteBuf buf, AABB bb) {
        buf.writeDouble(bb.minX);
        buf.writeDouble(bb.minY);
        buf.writeDouble(bb.minZ);
        buf.writeDouble(bb.maxX);
        buf.writeDouble(bb.maxY);
        buf.writeDouble(bb.maxZ);
    }

    public static AABB readAABB(RegistryFriendlyByteBuf buf) {
        return new AABB(
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void handle(ClientPacketContext context) {
        if (this.excludedPlayer != null && context.player() != null
                && this.excludedPlayer.equals(context.player().getUUID())) {
            return;
        }
        Entity entity = context.level().getEntity(this.glueEntityId);
        if (entity instanceof FragileGlueEntity glue) {
            glue.setBounds(this.bounds);
        } else {
            FragileGlueDiagnostics.clientWarn(
                    "收到易碎胶边界同步包，但客户端找不到实体 id=%s", this.glueEntityId);
        }
    }
}
