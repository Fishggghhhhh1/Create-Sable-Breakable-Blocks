package com.mc123.fragileglue.network;

import com.mc123.fragileglue.FragileGlueMod;
import foundry.veil.api.network.VeilPacketManager;

public final class FragileGlueNetwork {
    public static final VeilPacketManager INSTANCE = VeilPacketManager.create(FragileGlueMod.MODID, "1.0");

    private FragileGlueNetwork() {
    }

    public static void init() {
        INSTANCE.registerServerbound(
                FragileGlueSpawnPacket.TYPE, FragileGlueSpawnPacket.CODEC, FragileGlueSpawnPacket::handle);
        INSTANCE.registerServerbound(
                FragileGlueChangeBoundsPacket.TYPE, FragileGlueChangeBoundsPacket.CODEC, FragileGlueChangeBoundsPacket::handle);
        INSTANCE.registerClientbound(
                FragileGlueSyncBoundsPacket.TYPE, FragileGlueSyncBoundsPacket.CODEC, FragileGlueSyncBoundsPacket::handle);
        INSTANCE.registerServerbound(
                FragileGlueDiagnosticsRequestPacket.TYPE, FragileGlueDiagnosticsRequestPacket.CODEC,
                FragileGlueDiagnosticsRequestPacket::handle);
        INSTANCE.registerClientbound(
                FragileGlueDiagnosticsResponsePacket.TYPE, FragileGlueDiagnosticsResponsePacket.CODEC,
                FragileGlueDiagnosticsResponsePacket::handle);
    }
}
