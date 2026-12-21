// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** What a {@link CommandSenderBridge} is, so the platform can build a command source (ADR-034). */
public enum SenderKind {
    PLAYER,
    CONSOLE,
    COMMAND_BLOCK,
    COMMAND_BLOCK_MINECART,
    RCON,
    PROXIED,
    FEEDBACK_FORWARDING,
    /** A non-player entity running a command (for example through {@code /execute as}). */
    ENTITY,
    /** Not mappable; dispatching as it throws {@link IllegalArgumentException}, as Paper does. */
    OTHER
}
