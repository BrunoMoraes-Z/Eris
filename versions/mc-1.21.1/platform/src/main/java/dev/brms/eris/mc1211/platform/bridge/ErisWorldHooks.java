// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BorderHooks;
import dev.brms.eris.bridge.ChunkHooks;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.GameRuleChange;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.LootFill;
import dev.brms.eris.bridge.PortalHooks;
import dev.brms.eris.bridge.RaidHooks;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.SpawnChanged;
import dev.brms.eris.bridge.TimeSkip;
import dev.brms.eris.bridge.WeatherChange;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldHooks;
import dev.brms.eris.bridge.WorldInit;
import dev.brms.eris.bridge.WorldLoad;
import dev.brms.eris.bridge.WorldSaving;
import dev.brms.eris.bridge.WorldUnload;
import dev.brms.eris.mc1211.platform.LightningMixinSupport;
import dev.brms.eris.mc1211.platform.WeatherMixinSupport;
import dev.brms.eris.mc1211.platform.WorldEventMixinSupport;
import java.util.Optional;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.storage.DerivedLevelData;
import net.minecraft.world.level.storage.ServerLevelData;

/**
 * World hooks. Init, load and unload are fired by {@link McWorlds} from {@code LevelEvent.Load} and
 * {@code Unload}, and init and load of a created world by {@link ErisWorldLifecycle}; lightning by
 * the join listener of {@link ErisEntityHooks}, and weather by the weather Mixin and {@link
 * McWorld} (ADR-050); save, time skip, spawn change and game rules by the Mixins of ADR-070 and
 * {@link McWorld}. All on the server thread.
 */
final class ErisWorldHooks
        implements WorldHooks, WeatherMixinSupport.Handler, WorldEventMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final ErisPortalHooks portals;
    private final ErisChunkHooks chunks;
    private final ErisBorderHooks borders;
    private final ErisRaidHooks raids;
    private final ErisLootHooks loot;
    private final SimpleHookPoint<WorldSaving> save;
    private final SimpleHookPoint<TimeSkip> timeSkip;
    private final SimpleHookPoint<SpawnChanged> spawnChange;
    private final SimpleHookPoint<GameRuleChange> gameRule;
    private final ActivatingHookPoint<WorldSaving> saveActive;
    private final ActivatingHookPoint<TimeSkip> timeSkipActive;
    private final ActivatingHookPoint<SpawnChanged> spawnChangeActive;
    private final ActivatingHookPoint<GameRuleChange> gameRuleActive;
    // Server thread: a handler that saves, or sets the same rule, does not ask again.
    private ServerLevel savingLevel;
    private String askingRule;
    private boolean eventFailed;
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
        this.bridge = bridge;
        this.portals = new ErisPortalHooks(bridge, logger);
        this.borders = new ErisBorderHooks(bridge, logger);
        this.raids = new ErisRaidHooks(bridge, logger);
        this.loot = new ErisLootHooks(bridge, logger);
        this.save = new SimpleHookPoint<>("world.save", logger);
        this.timeSkip = new SimpleHookPoint<>("world.timeSkip", logger);
        this.spawnChange = new SimpleHookPoint<>("world.spawnChange", logger);
        this.gameRule = new SimpleHookPoint<>("world.gameRule", logger);
        this.saveActive = new ActivatingHookPoint<>(save, this::sync);
        this.timeSkipActive = new ActivatingHookPoint<>(timeSkip, this::sync);
        this.spawnChangeActive = new ActivatingHookPoint<>(spawnChange, this::sync);
        this.gameRuleActive = new ActivatingHookPoint<>(gameRule, this::sync);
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
    public BorderHooks border() {
        return borders;
    }

    @Override
    public RaidHooks raids() {
        return raids;
    }

    @Override
    public HookPoint<LootFill> loot() {
        return loot.loot();
    }

    @Override
    public HookPoint<WorldSaving> save() {
        return saveActive;
    }

    @Override
    public HookPoint<TimeSkip> timeSkip() {
        return timeSkipActive;
    }

    @Override
    public HookPoint<SpawnChanged> spawnChange() {
        return spawnChangeActive;
    }

    @Override
    public HookPoint<GameRuleChange> gameRule() {
        return gameRuleActive;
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
        boolean worldEvents =
                save.hasSubscribers()
                        || timeSkip.hasSubscribers()
                        || spawnChange.hasSubscribers()
                        || gameRule.hasSubscribers();
        WorldEventMixinSupport.set(worldEvents ? this : null);
    }

    synchronized void close() {
        closed = true;
        portals.close();
        chunks.close();
        borders.close();
        raids.close();
        loot.close();
        WorldEventMixinSupport.clear(this);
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
            PromotionGuard.fire(weather, change);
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

    // --- ADR-070 track W ------------------------------------------------------------------

    /** The world of a level for an event; null off the server thread or for an unknown level. */
    private McWorld worldFor(ServerLevel level) {
        return level.getServer().isSameThread() ? bridge.worldOf(level) : null;
    }

    @Override
    public void saving(ServerLevel level) {
        if (savingLevel == level) {
            return;
        }
        ServerLevel outer = savingLevel;
        savingLevel = level;
        try {
            McWorld world = save.hasSubscribers() ? worldFor(level) : null;
            if (world != null) {
                save.fire(new WorldSaving(world));
            }
        } catch (Throwable t) {
            eventFailed("save", t);
        } finally {
            savingLevel = outer;
        }
    }

    @Override
    public TimeSkip timeSkip(ServerLevel level, TimeSkip.Cause cause, long amount) {
        try {
            McWorld world = timeSkip.hasSubscribers() ? worldFor(level) : null;
            if (world == null) {
                return null;
            }
            TimeSkip skip = new TimeSkip(world, cause, amount);
            timeSkip.fire(skip);
            return skip;
        } catch (Throwable t) {
            eventFailed("time skip", t);
            return null;
        }
    }

    @Override
    public void spawnChanged(ServerLevel level, BlockPos previous, float previousAngle) {
        try {
            McWorld world =
                    spawnChange.hasSubscribers() && !PromotionGuard.active()
                            ? worldFor(level)
                            : null;
            if (world != null) {
                spawnChange.fire(
                        new SpawnChanged(
                                world,
                                new LocationRecord(
                                        world.key(),
                                        previous.getX(),
                                        previous.getY(),
                                        previous.getZ(),
                                        previousAngle,
                                        0)));
            }
        } catch (Throwable t) {
            eventFailed("spawn change", t);
        }
    }

    @Override
    public boolean gameRuleCommand(CommandSourceStack source, GameRules.Key<?> key, String value) {
        try {
            McWorld world = worldFor(source.getLevel());
            if (world == null) {
                return true;
            }
            GameRuleChange change =
                    askRule(world, Optional.of(bridge.sender(source)), key.getId(), value);
            if (change == null) {
                return true;
            }
            if (change.cancelled()) {
                return false;
            }
            if (change.value().equals(value)) {
                return true;
            }
            McWorldWrites.setGameRule(
                    source.getServer(), source.getServer().overworld(), key, change.value());
            return false;
        } catch (Throwable t) {
            eventFailed("game rule", t);
            return true;
        }
    }

    /** Asks about a rule change; null when nobody listens or this rule is being asked about. */
    GameRuleChange askRule(
            WorldBridge world, Optional<CommandSenderBridge> sender, String rule, String value) {
        if (!gameRule.hasSubscribers() || rule.equals(askingRule)) {
            return null;
        }
        String outer = askingRule;
        askingRule = rule;
        try {
            GameRuleChange change = new GameRuleChange(world, sender, rule, value);
            gameRule.fire(change);
            return change;
        } finally {
            askingRule = outer;
        }
    }

    private void eventFailed(String what, Throwable t) {
        if (!eventFailed) {
            eventFailed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }
}
