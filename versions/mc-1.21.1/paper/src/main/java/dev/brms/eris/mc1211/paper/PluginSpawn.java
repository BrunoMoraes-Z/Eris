// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import java.util.function.Consumer;
import org.bukkit.entity.Entity;
import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;

/**
 * What a spawn a plugin asked for carries that the bridge's spawn hook does not: its reason and the
 * function to run on the entity before it is added. The game fires the hook synchronously inside
 * {@code World#spawnEntity}, so the binding notes both on the calling (server) thread for the
 * duration of the call and the hook reads them: Paper's {@code World#spawnEntity} fires {@code
 * CreatureSpawnEvent} with {@code CUSTOM} (or the reason given), and WorldGuard's {@code
 * Entities#isPluginSpawning} depends on that. A spawn the game starts on its own finds no note and
 * keeps {@code DEFAULT}.
 */
final class PluginSpawn {

    private static final ThreadLocal<SpawnReason> CURRENT = new ThreadLocal<>();

    private static final ThreadLocal<Setup> SETUP = new ThreadLocal<>();

    private PluginSpawn() {}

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

    /** Notes a setup function for the next spawn of its type; hand the result back to restore. */
    static Setup expect(Setup setup) {
        Setup previous = SETUP.get();
        SETUP.set(setup);
        return previous;
    }

    static void restore(Setup previous) {
        if (previous == null) {
            SETUP.remove();
        } else {
            SETUP.set(previous);
        }
    }

    /** The setup waiting for this entity, once; null for a spawn without one. */
    static Setup claim(EntityBridge entity) {
        Setup setup = SETUP.get();
        if (setup == null || setup.seen != null || !setup.typeKey.equals(entity.typeKey())) {
            return null;
        }
        return setup;
    }

    /** The function of one spawn call, and what became of it. */
    static final class Setup {

        private final String typeKey;
        private final Consumer<? super Entity> function;
        private Entity seen;
        private Throwable failure;

        Setup(String typeKey, Consumer<? super Entity> function) {
            this.typeKey = typeKey;
            this.function = function;
        }

        /**
         * Runs the function in the spawn hook, before the entity is in the world. False when it
         * threw: the entity must not be added, and {@link #finish} rethrows.
         */
        boolean apply(Entity entity) {
            seen = entity;
            try {
                function.accept(entity);
                return true;
            } catch (Throwable t) {
                failure = t;
                return false;
            }
        }

        /**
         * Ends the call. When the hook never ran (nothing listens for spawns) the function runs on
         * the entity just added, which is removed again if it throws.
         *
         * @param spawned what the game handed back, null when it refused the entity
         */
        Entity finish(Entity spawned) {
            if (seen == null) {
                if (spawned != null && !apply(spawned)) {
                    spawned.remove();
                }
            }
            if (failure instanceof RuntimeException thrown) {
                throw thrown;
            }
            if (failure instanceof Error thrown) {
                throw thrown;
            }
            if (failure != null) {
                throw new IllegalStateException("Spawn function failed", failure);
            }
            return spawned != null ? spawned : seen;
        }
    }
}
