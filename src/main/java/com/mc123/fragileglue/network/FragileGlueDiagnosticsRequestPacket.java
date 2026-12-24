package com.mc123.fragileglue.network;

import com.mc123.fragileglue.FragileGlueDiagnostics;
import com.mc123.fragileglue.FragileGlueMod;
import foundry.veil.api.network.VeilPacketManager;
import foundry.veil.api.network.handler.ServerPacketContext;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;

/**
 * Client -> server: the player pressed F3+F and asks for the recent server warnings.
 * The server decides whether that player may see server-side warnings.
 */
public record FragileGlueDiagnosticsRequestPacket() implements CustomPacketPayload {
    public static final CustomPacketPayload.Type<FragileGlueDiagnosticsRequestPacket> TYPE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath(
                    FragileGlueMod.MODID, "fragile_glue_diagnostics_request"));
    public static final StreamCodec<RegistryFriendlyByteBuf, FragileGlueDiagnosticsRequestPacket> CODEC =
            StreamCodec.of((buf, packet) -> {}, buf -> new FragileGlueDiagnosticsRequestPacket());

    @Override
    public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    public void handle(ServerPacketContext context) {
        ServerPlayer player = context.player();
        MinecraftServer server = context.server();
        // Server-side authorization: singleplayer owner or an operator (permission level 2+).
        boolean allowed = server.isSingleplayerOwner(player.getGameProfile())
                || server.getPlayerList().isOp(player.getGameProfile());
        List<FragileGlueDiagnostics.Warning> warnings = allowed
                ? FragileGlueDiagnostics.snapshot(true)
                : List.of();
        VeilPacketManager.player(player).sendPacket(
                new FragileGlueDiagnosticsResponsePacket(allowed, warnings));
    }
}
