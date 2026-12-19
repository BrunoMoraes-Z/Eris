// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.WorldHooks;
import dev.brms.eris.bridge.WorldLoad;
import dev.brms.eris.bridge.WorldUnload;

/**
 * World lifecycle hooks, fired by {@link McWorlds} from {@code LevelEvent.Load} and {@code Unload}
 * on the server thread.
 */
final class ErisWorldHooks implements WorldHooks {

    private final SimpleHookPoint<WorldLoad> load;
    private final SimpleHookPoint<WorldUnload> unload;

    ErisWorldHooks(System.Logger logger) {
        this.load = new SimpleHookPoint<>("world.load", logger);
        this.unload = new SimpleHookPoint<>("world.unload", logger);
    }

    void fireLoad(WorldLoad event) {
        load.fire(event);
    }

    void fireUnload(WorldUnload event) {
        unload.fire(event);
    }

    @Override
    public HookPoint<WorldLoad> load() {
        return load;
    }

    @Override
    public HookPoint<WorldUnload> unload() {
        return unload;
    }
}
