// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;

/** Entity hooks. The hook points exist and never fire until the M2 platform track wires them. */
final class ErisEntityHooks implements EntityHooks {

    private final SimpleHookPoint<EntitySpawn> spawn;
    private final SimpleHookPoint<EntityDeath> death;
    private final SimpleHookPoint<EntityTeleport> teleport;

    ErisEntityHooks(System.Logger logger) {
        this.spawn = new SimpleHookPoint<>("entity.spawn", logger);
        this.death = new SimpleHookPoint<>("entity.death", logger);
        this.teleport = new SimpleHookPoint<>("entity.teleport", logger);
    }

    @Override
    public HookPoint<EntitySpawn> spawn() {
        return spawn;
    }

    @Override
    public HookPoint<EntityDeath> death() {
        return death;
    }

    @Override
    public HookPoint<EntityTeleport> teleport() {
        return teleport;
    }
}
