// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockBurn;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockIgnite;
import dev.brms.eris.bridge.BlockSpread;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.FireMixinSupport;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.BaseFireBlock;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FireBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The fire hooks of ADR-039. All three are decided at the action site by the fire Mixins, after
 * every mod had its say, so a cancel is final. Each site's switch ({@link FireMixinSupport}) is on
 * only while a plugin listens to an event that site can fire.
 *
 * <p>Order as on Paper 1.21.1 build 133: a spreading fire fires ignite and then spread, and the
 * state to be set is read after the ignite listeners ran. For a target that already is fire Paper
 * skips ignite, spread and the write. The game never gets there, because only an empty block has
 * ignite odds; if a mod changes that, Eris skips ignite only.
 */
final class ErisFireHooks implements FireMixinSupport.Handler {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<BlockIgnite> igniteHook;
    private final SimpleHookPoint<BlockBurn> burnHook;
    private final SimpleHookPoint<BlockSpread> spreadHook;
    private final ActivatingHookPoint<BlockIgnite> igniteActive;
    private final ActivatingHookPoint<BlockBurn> burnActive;
    private final ActivatingHookPoint<BlockSpread> spreadActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // A level's key text: the game builds a new String on every ResourceLocation#toString.
    private final Map<ResourceKey<Level>, String> worldKeys = new ConcurrentHashMap<>();
    // Guarded by this.
    private boolean closed;
    // Told when the ignite subscribers may have changed: the fluid placement site serves them too.
    private Runnable igniteChanged = () -> {};

    ErisFireHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.igniteHook = new SimpleHookPoint<>("block.ignite", logger);
        this.burnHook = new SimpleHookPoint<>("block.burn", logger);
        this.spreadHook = new SimpleHookPoint<>("block.spread", logger);
        this.igniteActive = new ActivatingHookPoint<>(igniteHook, this::sync);
        this.burnActive = new ActivatingHookPoint<>(burnHook, this::sync);
        this.spreadActive = new ActivatingHookPoint<>(spreadHook, this::sync);
    }

    HookPoint<BlockIgnite> ignite() {
        return igniteActive;
    }

    HookPoint<BlockBurn> burn() {
        return burnActive;
    }

    HookPoint<BlockSpread> spread() {
        return spreadActive;
    }

    boolean hasIgniteSubscribers() {
        return igniteHook.hasSubscribers();
    }

    void whenIgniteChanges(Runnable listener) {
        this.igniteChanged = listener;
    }

    private void sync() {
        synchronized (this) {
            if (closed) {
                return;
            }
            boolean ignites = igniteHook.hasSubscribers();
            FireMixinSupport.set(
                    ignites ? this : null,
                    ignites || spreadHook.hasSubscribers() ? this : null,
                    burnHook.hasSubscribers() ? this : null);
        }
        // Outside the lock: the listener takes its own.
        igniteChanged.run();
    }

    synchronized void close() {
        closed = true;
        FireMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris fire hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    private String worldKey(Level level) {
        return worldKeys.computeIfAbsent(level.dimension(), key -> key.location().toString());
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    @Override
    public boolean igniteRefused(
            ServerLevel level,
            BlockPos pos,
            BlockIgnite.Cause cause,
            BlockPos source,
            Entity entity) {
        try {
            if (!igniteHook.hasSubscribers()) {
                return false;
            }
            BlockIgnite payload =
                    new BlockIgnite(
                            worldKey(level),
                            coord(pos),
                            cause,
                            source == null ? Optional.empty() : Optional.of(coord(source)),
                            entity == null ? Optional.empty() : Optional.of(bridge.entity(entity)));
            PromotionGuard.fire(igniteHook, payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("ignite", t);
            return false;
        }
    }

    @Override
    public boolean spread(
            ServerLevel level, BlockPos target, BlockState state, int flags, BlockPos source) {
        try {
            BlockState placed = state;
            if (igniteHook.hasSubscribers() && !level.getBlockState(target).is(Blocks.FIRE)) {
                // A listener may change blocks, and Paper reads the state after this event. Only
                // a change of what the world itself would give replaces the state the game
                // built, so a mod's own change of that state stands.
                BlockState before = reread(level, target, state);
                // The position of the fire loop is mutable: the payloads copy its coordinates.
                if (igniteRefused(level, target, BlockIgnite.Cause.SPREAD, source, null)) {
                    return false;
                }
                BlockState after = reread(level, target, state);
                if (after != before) {
                    placed = after;
                }
            }
            if (spreadHook.hasSubscribers() && !PromotionGuard.active()) {
                BlockState proposed = placed;
                BlockSpread payload =
                        new BlockSpread(
                                worldKey(level),
                                coord(target),
                                coord(source),
                                () -> McBlocks.format(proposed));
                spreadHook.fire(payload);
                if (payload.cancelled()) {
                    return false;
                }
                if (payload.edited()) {
                    Optional<BlockState> edited = McBlocks.parse(payload.newState());
                    if (edited.isPresent()) {
                        level.setBlock(target, edited.get(), flags);
                        return false;
                    }
                    if (failures.add("spread.state")) {
                        logger.log(
                                System.Logger.Level.WARNING,
                                "A plugin set a block state on BlockSpreadEvent that does not"
                                        + " parse; the game's own state is used: "
                                        + payload.newState());
                    }
                }
            }
            if (placed != state) {
                level.setBlock(target, placed, flags);
                return false;
            }
            return true;
        } catch (Throwable t) {
            failed("spread", t);
            return true;
        }
    }

    /**
     * {@code FireBlock#getStateWithAge} of {@code state}'s age against the world as it is now.
     * Returns {@code state} itself when nothing around the target changed.
     */
    private static BlockState reread(ServerLevel level, BlockPos target, BlockState state) {
        BlockState now = BaseFireBlock.getState(level, target);
        return now.is(Blocks.FIRE) && state.hasProperty(FireBlock.AGE)
                ? now.setValue(FireBlock.AGE, state.getValue(FireBlock.AGE))
                : now;
    }

    @Override
    public boolean burnRefused(ServerLevel level, BlockPos pos, Direction face) {
        try {
            if (!burnHook.hasSubscribers() || PromotionGuard.active()) {
                return false;
            }
            BlockBurn payload =
                    new BlockBurn(worldKey(level), coord(pos), coord(pos.relative(face)));
            burnHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("burn", t);
            return false;
        }
    }
}
