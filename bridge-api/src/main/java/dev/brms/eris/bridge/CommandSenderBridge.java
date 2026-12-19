// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Whoever runs a command: a player, the console or another source. */
public interface CommandSenderBridge {

    /** The sender's name. */
    @AnyThread
    String name();

    /**
     * Sends legacy-formatted text ({@code &sect;} colour codes allowed) to the sender. Plain text
     * is a valid special case.
     */
    @MainThread
    void sendMessage(String legacyText);

    /**
     * Sends a Minecraft JSON text component, the format Minecraft itself parses and Adventure's
     * Gson serializer produces. Chosen so the contract depends on neither Minecraft nor Adventure.
     */
    @MainThread
    void sendComponent(String componentJson);

    /** Whether the sender holds {@code permission}. Operators hold every permission. */
    @MainThread
    boolean hasPermission(String permission);
}
