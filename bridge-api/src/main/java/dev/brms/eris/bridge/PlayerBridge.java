// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.UUID;

/** A connected player. Identity is the UUID, never a game object. */
public interface PlayerBridge extends CommandSenderBridge {

    /** The player's stable identity. */
    @AnyThread
    UUID uuid();

    /**
     * The current game object behind this player, opaque on purpose: {@code bridge-api} must not
     * name Minecraft types. It is the live {@code ServerPlayer} and changes on respawn and
     * dimension change, so never cache it. {@code null} when the player has left.
     *
     * <p>Only {@code versions/*}{@code /platform} (the implementer) and the CraftBukkit layer
     * {@code versions/*}{@code /craftbukkit} may call it; an architecture rule enforces this
     * (ADR-012, roadmap G3).
     */
    @MainThread
    Object nativeHandle();
}
