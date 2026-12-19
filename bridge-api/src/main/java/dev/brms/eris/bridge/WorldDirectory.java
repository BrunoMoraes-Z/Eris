// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * The loaded worlds. Backed by a copy-on-write snapshot the platform keeps current from the
 * NeoForge level load and unload events, so every lookup is safe from any thread (Paper's {@code
 * Bukkit.getWorld} is unguarded, so plugins call it from async tasks).
 */
@AnyThread
public interface WorldDirectory {

    /** The loaded worlds; the overworld first, then in load order. */
    List<WorldBridge> list();

    /** Looks a world up by dimension key. */
    Optional<WorldBridge> byKey(String key);

    /** Looks a world up by Bukkit name (case-insensitive, as Paper). */
    Optional<WorldBridge> byName(String name);

    /** Looks a world up by Bukkit UUID. */
    Optional<WorldBridge> byUuid(UUID uuid);

    /** The default world: the overworld, the world Paper reports first. */
    WorldBridge defaultWorld();
}
