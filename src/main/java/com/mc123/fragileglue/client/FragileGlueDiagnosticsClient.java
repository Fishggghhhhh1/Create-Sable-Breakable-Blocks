package com.mc123.fragileglue.client;

import com.mc123.fragileglue.FragileGlueDiagnostics;
import com.mc123.fragileglue.network.FragileGlueDiagnosticsRequestPacket;
import com.mc123.fragileglue.network.FragileGlueDiagnosticsResponsePacket;
import com.mojang.blaze3d.platform.InputConstants;
import foundry.veil.api.network.VeilPacketManager;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * Client-side F3+F handler: asks the server for recent server warnings (permission checked on
 * the server) and prints the latest 10 warnings to the local chat HUD.
 */
public final class FragileGlueDiagnosticsClient {
    private static boolean f3fWasDown = false;

    private FragileGlueDiagnosticsClient() {
    }

    public static void onClientTick(ClientTickEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        long window = minecraft.getWindow().getWindow();
        boolean down = InputConstants.isKeyDown(window, GLFW.GLFW_KEY_F3)
                && InputConstants.isKeyDown(window, GLFW.GLFW_KEY_F);
        if (down && !f3fWasDown && minecraft.player != null) {
            if (minecraft.getConnection() != null) {
                VeilPacketManager.server().sendPacket(new FragileGlueDiagnosticsRequestPacket());
            } else {
                showWarnings(new FragileGlueDiagnosticsResponsePacket(false, List.of()));
            }
        }
        f3fWasDown = down;
    }

    public static void showWarnings(FragileGlueDiagnosticsResponsePacket response) {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null) {
            return;
        }

        List<DisplayWarning> lines = new ArrayList<>();
        for (FragileGlueDiagnostics.Warning warning : FragileGlueDiagnostics.snapshot(false)) {
            lines.add(new DisplayWarning(warning.timestamp(), "客户端", warning.message()));
        }
        if (response.serverWarningsAllowed()) {
            for (FragileGlueDiagnostics.Warning warning : response.serverWarnings()) {
                lines.add(new DisplayWarning(warning.timestamp(), "服务端", warning.message()));
            }
        }
        lines.sort(Comparator.comparingLong(DisplayWarning::timestamp));
        if (lines.size() > FragileGlueDiagnostics.MAX_LINES) {
            lines = lines.subList(lines.size() - FragileGlueDiagnostics.MAX_LINES, lines.size());
        }

        if (lines.isEmpty()) {
            minecraft.player.displayClientMessage(Component.literal("§e[易碎胶] §7最近没有警告"), false);
            return;
        }
        for (DisplayWarning line : lines) {
            minecraft.player.displayClientMessage(
                    Component.literal("§e[易碎胶/" + line.side() + "] §r" + line.message()), false);
        }
    }

    private record DisplayWarning(long timestamp, String side, String message) {
    }
}
