// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.BlockRef;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.world.entity.Entity;

/**
 * The dispenser that fired each projectile (ADR-027 section 5). A synchronized weak map: no field
 * is added to {@code Projectile}, nothing is persisted (Paper's {@code projectileSource} is not
 * either), and an entry dies with its entity. Written on the server thread by the dispenser Mixin
 * and only while a plugin runtime is open; read from any thread through the bridge.
 */
public final class DispenserSources {

    private static final Map<Entity, BlockRef> SOURCES =
            Collections.synchronizedMap(new WeakHashMap<>());

    private DispenserSources() {}

    /** Records the dispenser that is about to spawn {@code projectile}. */
    public static void put(Entity projectile, BlockRef source) {
        SOURCES.put(projectile, source);
    }

    /** The dispenser of {@code projectile}, or null. */
    public static BlockRef get(Entity projectile) {
        return SOURCES.get(projectile);
    }

    /** Forgets the dispenser of {@code projectile} (a new shooter was set). */
    public static void remove(Entity projectile) {
        SOURCES.remove(projectile);
    }
}
