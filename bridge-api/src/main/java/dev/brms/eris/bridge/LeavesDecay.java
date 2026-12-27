// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A leaf block too far from a trunk is about to drop its loot and disappear (ADR-064; Bukkit {@code
 * LeavesDecayEvent}). A cancel keeps the block; the game asks again at a later random tick. When a
 * handler changed the block itself, the platform leaves it alone.
 *
 * <p>Not {@link Vetoable}: there is no NeoForge event. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class LeavesDecay {

    private final String worldKey;
    private final BlockCoord position;
    private boolean cancelled;

    public LeavesDecay(String worldKey, BlockCoord position) {
        this.worldKey = Objects.requireNonNull(worldKey, "worldKey");
        this.position = Objects.requireNonNull(position, "position");
    }

    public String worldKey() {
        return worldKey;
    }

    public BlockCoord position() {
        return position;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
