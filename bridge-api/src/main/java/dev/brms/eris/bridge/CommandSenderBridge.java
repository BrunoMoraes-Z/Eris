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
     *
     * <p>The format is the one of the Minecraft version the platform runs on (1.21.1 here): it is
     * version-specific, and the platform parses it with that version's own component codec. Text
     * that does not parse is delivered as plain text instead of throwing. {@link
     * #sendMessage(String)} stays the cheap path for plain and legacy-formatted text: it needs no
     * JSON round trip.
     */
    @MainThread
    void sendComponent(String componentJson);

    /** Whether the sender holds {@code permission}. Operators hold every permission. */
    @MainThread
    boolean hasPermission(String permission);

    /** What this sender is; {@link SenderKind#OTHER} by default (ADR-034). */
    @AnyThread
    default SenderKind kind() {
        // ADR-034 track 2
        return SenderKind.OTHER;
    }

    /**
     * The entity behind a sender of kind {@code ENTITY} or {@code COMMAND_BLOCK_MINECART}; null for
     * every other kind (ADR-034 Amendment A).
     */
    @MainThread
    default EntityBridge entity() {
        return null;
    }

    /**
     * Where a sender of kind {@code COMMAND_BLOCK} sits (world key and the block position as the
     * coordinates); null for every other kind (ADR-034 Amendment A).
     */
    @MainThread
    default LocationRecord blockOrigin() {
        return null;
    }
}
