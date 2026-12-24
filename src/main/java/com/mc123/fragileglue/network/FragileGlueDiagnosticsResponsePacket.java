package com.mc123.fragileglue.network;

import com.mc123.fragileglue.FragileGlueDiagnostics;
import com.mc123.fragileglue.FragileGlueMod;
import com.mc123.fragileglue.client.FragileGlueDiagnosticsClient;
import foundry.veil.api.network.handler.ClientPacketContext;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.ArrayList;
import java.util.List;

public record FragileGlueDiagnosticsResponsePacket(
        boolean serverWarningsAllowed,
        List<FragileGlueDiagnostics.Warning> serverWarnings
) implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<FragileGlueDiagnosticsResponsePacket> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(
                    FragileGlueMod.MODID, "fragile_glue_diagnostics_response"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FragileGlueDiagnosticsResponsePacket> CODEC =
            StreamCodec.of(FragileGlueDiagnosticsResponsePacket::writeToBuf,
                    FragileGlueDiagnosticsResponsePacket::readFromBuf);

    private static void writeToBuf(RegistryFriendlyByteBuf buf, FragileGlueDiagnosticsResponsePacket packet) {
        buf.writeBoolean(packet.serverWarningsAllowed());
        List<FragileGlueDiagnostics.Warning> warnings = packet.serverWarnings();
        int count = Math.min(warnings.size(), FragileGlueDiagnostics.MAX_LINES);
        buf.writeVarInt(count);
        for (int i = 0; i < count; i++) {
            FragileGlueDiagnostics.Warning warning = warnings.get(i);
            buf.writeLong(warning.timestamp());
            buf.writeUtf(warning.message(), 4096);
        }
    }

    private static FragileGlueDiagnosticsResponsePacket readFromBuf(RegistryFriendlyByteBuf buf) {
        boolean allowed = buf.readBoolean();
        int count = Math.min(buf.readVarInt(), FragileGlueDiagnostics.MAX_LINES);
        List<FragileGlueDiagnostics.Warning> warnings = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            warnings.add(new FragileGlueDiagnostics.Warning(buf.readLong(), buf.readUtf(4096)));
        }
        return new FragileGlueDiagnosticsResponsePacket(allowed, warnings);
    }

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void handle(ClientPacketContext context) {
        FragileGlueDiagnosticsClient.showWarnings(this);
    }
}
