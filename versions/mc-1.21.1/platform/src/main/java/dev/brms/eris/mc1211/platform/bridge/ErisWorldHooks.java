// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ChunkHooks;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.bridge.PortalHooks;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.WeatherChange;
import dev.brms.eris.bridge.WorldHooks;
import dev.brms.eris.bridge.WorldInit;
import dev.brms.eris.bridge.WorldLoad;
import dev.brms.eris.bridge.WorldUnload;
import dev.brms.eris.mc1211.platform.LightningMixinSupport;
import dev.brms.eris.mc1211.platform.WeatherMixinSupport;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;

/**
 * World hooks. Init, load and unload are fired by {@link McWorlds} from {@code LevelEvent.Load} and
 * {@code Unload}, and init and load of a created world by {@link ErisWorldLifecycle}; lightning by
 * the join listener of {@link ErisEntityHooks}, and weather by the weather Mixin and {@link
 * McWorld} (ADR-050). All on the server thread.
 */
final class ErisWorldHooks implements WorldHooks, WeatherMixinSupport.Handler {

    private final ErisPortalHooks portals;
    private final ErisChunkHooks chunks;
    private final System.Logger logger;
    private final SimpleHookPoint<WorldInit> init;
    private final SimpleHookPoint<WorldLoad> load;
    private final SimpleHookPoint<WorldUnload> unload;
    private final SimpleHookPoint<WeatherChange> weather;
    private final SimpleHookPoint<LightningStrike> lightning;
    private final ActivatingHookPoint<WeatherChange> weatherActive;
    private final ActivatingHookPoint<LightningStrike> lightningActive;
    // Guarded by this.
    private boolean closed;
    private boolean weatherFailed;

    ErisWorldHooks(ErisGameBridge bridge, System.Logger logger) {
        this.portals = new ErisPortalHooks(bridge, logger);
        this.logger = logger;
        this.init = new SimpleHookPoint<>("world.init", logger);
        this.load = new SimpleHookPoint<>("world.load", logger);
        this.unload = new SimpleHookPoint<>("world.unload", logger);
        this.weather = new SimpleHookPoint<>("world.weather", logger);
        this.lightning = new SimpleHookPoint<>("world.lightning", logger);
        this.weatherActive = new ActivatingHookPoint<>(weather, this::sync);
        this.lightningActive = new ActivatingHookPoint<>(lightning, this::sync);
        this.chunks = new ErisChunkHooks(bridge, logger);
    }

    @Override
    public ChunkHooks chunks() {
        return chunks;
    }

    /** Fires the init hook of a world, when anyone listens. */
    void fireInit(McWorld world) {
        if (init.hasSubscribers()) {
            init.fire(new WorldInit(world));
        }
    }

    /** Fires the load hook of a world, when anyone listens. */
    void fireLoad(McWorld world) {
        if (load.hasSubscribers()) {
            load.fire(new WorldLoad(world));
        }
    }

    void fireUnload(WorldUnload event) {
        unload.fire(event);
    }

    @Override
    public PortalHooks portals() {
        return portals;
    }

    @Override
    public HookPoint<WorldInit> init() {
        return init;
    }

    @Override
    public HookPoint<WorldLoad> load() {
        return load;
    }

    @Override
    public HookPoint<WorldUnload> unload() {
        return unload;
    }

    @Override
    public HookPoint<WeatherChange> weather() {
        return weatherActive;
    }

    @Override
    public HookPoint<LightningStrike> lightning() {
        return lightningActive;
    }

    /** The plain hook point the join listener fires. */
    SimpleHookPoint<LightningStrike> lightningHook() {
        return lightning;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        WeatherMixinSupport.set(weather.hasSubscribers() ? this : null);
        LightningMixinSupport.setActive(lightning.hasSubscribers());
    }

    synchronized void close() {
        closed = true;
        portals.close();
        chunks.close();
        WeatherMixinSupport.clear(this);
        LightningMixinSupport.setActive(false);
        // Called when the server stops, on its thread: let go of the last noted entity.
        LightningMixinSupport.clear();
    }

    @Override
    public boolean allows(
            ServerLevel level,
            ServerLevelData data,
            WeatherChange.Kind kind,
            boolean state,
            WeatherChange.Cause cause) {
        try {
            // Derived data ignores the write, but the weather cycle of such a world still runs.
            if (!weather.hasSubscribers()
                    || data instanceof DerivedLevelData
                    || !level.getServer().isSameThread()
                    || state
                            == (kind == WeatherChange.Kind.RAIN
                                    ? data.isRaining()
                                    : data.isThundering())) {
                return true;
            }
            WeatherChange change =
                    new WeatherChange(level.dimension().location().toString(), kind, state, cause);
            weather.fire(change);
            return !change.cancelled();
        } catch (Throwable t) {
            if (!weatherFailed) {
                weatherFailed = true;
                logger.log(
                        System.Logger.Level.WARNING,
                        "Eris weather hook failed and was skipped (the game goes on): " + t);
            }
            return true;
        }
    }
}
