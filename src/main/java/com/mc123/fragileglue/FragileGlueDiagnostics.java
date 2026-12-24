package com.mc123.fragileglue;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;

/**
 * Keeps the most recent warning lines separately for the client and server sides.
 *
 * <p>Keeping two buffers matters for integrated servers: client and server run in the same
 * JVM, yet only client warnings belong to the local player while server warnings may only be
 * released by the server-side permission check.</p>
 */
public final class FragileGlueDiagnostics {
    public static final int MAX_LINES = 10;
    private static final WarningBuffer CLIENT = new WarningBuffer();
    private static final WarningBuffer SERVER = new WarningBuffer();

    private FragileGlueDiagnostics() {
    }

    public static void serverWarn(String message, Object... args) {
        String text = format(message, args);
        FragileGlueMod.LOGGER.warn("[FragileGlue/服务端] {}", text);
        SERVER.add(new Warning(System.currentTimeMillis(), text));
    }

    public static void clientWarn(String message, Object... args) {
        String text = format(message, args);
        FragileGlueMod.LOGGER.warn("[FragileGlue/客户端] {}", text);
        CLIENT.add(new Warning(System.currentTimeMillis(), text));
    }

    public static List<Warning> snapshot(boolean serverSide) {
        return (serverSide ? SERVER : CLIENT).snapshot();
    }

    private static String format(String message, Object... args) {
        if (args == null || args.length == 0) {
            return message;
        }
        try {
            return String.format(message, args);
        } catch (RuntimeException ignored) {
            return message + " " + java.util.Arrays.toString(args);
        }
    }

    public record Warning(long timestamp, String message) {
    }

    private static final class WarningBuffer {
        private final Deque<Warning> lines = new ArrayDeque<>();

        synchronized void add(Warning warning) {
            while (lines.size() >= MAX_LINES) {
                lines.removeFirst();
            }
            lines.addLast(warning);
        }

        synchronized List<Warning> snapshot() {
            return new ArrayList<>(lines);
        }
    }
}
