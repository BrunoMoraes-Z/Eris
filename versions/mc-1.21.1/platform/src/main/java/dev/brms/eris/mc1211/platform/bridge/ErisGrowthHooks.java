// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockFade;
import dev.brms.eris.bridge.BlockGrow;
import dev.brms.eris.bridge.GrowthHooks;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LeavesDecay;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.GrowthMixinSupport;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

/**
 * The growth and fade hooks of ADR-064, decided at the action site by the growth Mixins after every
 * mod had its say, so a cancel is final. Each switch ({@link GrowthMixinSupport}) is on only while
 * a plugin listens to the matching event.
 */
final class ErisGrowthHooks
        implements GrowthHooks,
                GrowthMixinSupport.Grow,
                GrowthMixinSupport.Fade,
                GrowthMixinSupport.Decay {

    private final System.Logger logger;
    private final SimpleHookPoint<BlockGrow> growHook;
    private final SimpleHookPoint<BlockFade> fadeHook;
    private final SimpleHookPoint<LeavesDecay> decayHook;
    private final ActivatingHookPoint<BlockGrow> growActive;
    private final ActivatingHookPoint<BlockFade> fadeActive;
    private final ActivatingHookPoint<LeavesDecay> decayActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // A level's key text: the game builds a new String on every ResourceLocation#toString.
    private final Map<ResourceKey<Level>, String> worldKeys = new ConcurrentHashMap<>();
    // Guarded by this.
    private boolean closed;

    ErisGrowthHooks(System.Logger logger) {
        this.logger = logger;
        this.growHook = new SimpleHookPoint<>("block.grow", logger);
        this.fadeHook = new SimpleHookPoint<>("block.fade", logger);
        this.decayHook = new SimpleHookPoint<>("block.leavesDecay", logger);
        this.growActive = new ActivatingHookPoint<>(growHook, this::sync);
        this.fadeActive = new ActivatingHookPoint<>(fadeHook, this::sync);
        this.decayActive = new ActivatingHookPoint<>(decayHook, this::sync);
    }

    @Override
    public HookPoint<BlockGrow> grow() {
        return growActive;
    }

    @Override
    public HookPoint<BlockFade> fade() {
        return fadeActive;
    }

    @Override
    public HookPoint<LeavesDecay> leavesDecay() {
        return decayActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        GrowthMixinSupport.set(
                growHook.hasSubscribers() ? this : null,
                fadeHook.hasSubscribers() ? this : null,
                decayHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        GrowthMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris growth hook '"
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
    public BlockState grown(ServerLevel level, BlockPos pos, BlockState state) {
        try {
            if (!growHook.hasSubscribers()) {
                return state;
            }
            BlockGrow payload =
                    new BlockGrow(worldKey(level), coord(pos), () -> McBlocks.format(state));
            // A player's bone meal runs inside NeoForge's block capture: what a plugin writes in
            // its handler is not part of the placement.
            boolean capturing = level.captureBlockSnapshots;
            level.captureBlockSnapshots = false;
            try {
                growHook.fire(payload);
            } finally {
                level.captureBlockSnapshots = capturing;
            }
            if (payload.cancelled()) {
                return null;
            }
            if (!payload.edited()) {
                return state;
            }
            Optional<BlockState> edited = McBlocks.parse(payload.newState());
            if (edited.isPresent()) {
                return edited.get();
            }
            if (failures.add("grow.state")) {
                logger.log(
                        System.Logger.Level.WARNING,
                        "A plugin set a block state on BlockGrowEvent that does not parse; the"
                                + " game's own state is used: "
                                + payload.newState());
            }
            return state;
        } catch (Throwable t) {
            failed("grow", t);
            return state;
        }
    }

    @Override
    public boolean fadeRefused(ServerLevel level, BlockPos pos, BlockState newState) {
        try {
            if (!fadeHook.hasSubscribers()) {
                return false;
            }
            BlockFade payload =
                    new BlockFade(worldKey(level), coord(pos), () -> McBlocks.format(newState));
            fadeHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("fade", t);
            return false;
        }
    }

    @Override
    public boolean decayRefused(ServerLevel level, BlockPos pos) {
        try {
            if (!decayHook.hasSubscribers()) {
                return false;
            }
            LeavesDecay payload = new LeavesDecay(worldKey(level), coord(pos));
            decayHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("leavesDecay", t);
            return false;
        }
    }
}
