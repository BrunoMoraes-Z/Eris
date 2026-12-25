// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;

/**
 * The reason of a spawn a plugin asked for, which the bridge's spawn hook does not carry. The game
 * fires the hook synchronously inside the call that adds the entity, so the binding notes the
 * reason on the calling (server) thread for the duration of the call and the hook reads it: Paper's
 * {@code World#spawnEntity} fires {@code CreatureSpawnEvent} with {@code CUSTOM} (or the reason
 * given), and WorldGuard's {@code Entities#isPluginSpawning} depends on that. A spawn the game
 * starts on its own finds no note and keeps {@code DEFAULT}.
 */
public final class PluginSpawn {

    private static final ThreadLocal<SpawnReason> CURRENT = new ThreadLocal<>();

    private PluginSpawn() {}

    /**
     * Runs a plugin's spawn with its reason. For the CraftBukkit facade, whose spawn does not go
     * through {@code World#spawnEntity} (ADR-059); server thread only.
     */
    public static void during(SpawnReason reason, Runnable spawn) {
        SpawnReason previous = begin(reason);
        try {
            spawn.run();
        } finally {
            end(previous);
        }
    }

    /** Starts a plugin spawn; hand the result back to {@link #end(SpawnReason)}. */
    static SpawnReason begin(SpawnReason reason) {
        SpawnReason previous = CURRENT.get();
        CURRENT.set(reason);
        return previous;
    }

    static void end(SpawnReason previous) {
        if (previous == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(previous);
        }
    }

    /** The reason a plugin gave on this thread, or {@code DEFAULT}. */
    static SpawnReason current() {
        SpawnReason reason = CURRENT.get();
        return reason == null ? SpawnReason.DEFAULT : reason;
    }
}
