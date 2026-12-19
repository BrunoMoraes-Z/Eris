// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** Entity hook points (M2 basics). All fire on the main thread. */
public interface EntityHooks {

    @AnyThread
    HookPoint<EntitySpawn> spawn();

    @AnyThread
    HookPoint<EntityDeath> death();

    /** Game-originated teleports only; see {@link EntityTeleport}. */
    @AnyThread
    HookPoint<EntityTeleport> teleport();
}
