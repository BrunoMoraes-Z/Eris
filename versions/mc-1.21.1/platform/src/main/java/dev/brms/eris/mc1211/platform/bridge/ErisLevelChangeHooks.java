// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockChanges;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.CauldronChange;
import dev.brms.eris.bridge.FluidLevelChange;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.MoistureChange;
import dev.brms.eris.bridge.SculkBloom;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.SpongeAbsorb;
import dev.brms.eris.mc1211.platform.LevelChangeMixinSupport;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BucketPickup;
import net.minecraft.world.level.block.LayeredCauldronBlock;
import net.minecraft.world.level.block.LiquidBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The cauldron, farmland, fluid level, sponge and sculk hooks (ADR-071), decided at the action site
 * by the Mixins, after every mod. A site's switch ({@link LevelChangeMixinSupport}) is on only
 * while a plugin listens to its event. A block a handler changed itself counts as a refusal, so
 * nothing it placed is overwritten.
 */
final class ErisLevelChangeHooks
        implements LevelChangeMixinSupport.Cauldron,
                LevelChangeMixinSupport.Moisture,
                LevelChangeMixinSupport.FluidLevel,
                LevelChangeMixinSupport.Sponge,
                LevelChangeMixinSupport.Sculk {

    /** The most one sculk cursor may carry: its codec refuses to save more. */
    private static final int MAX_CHARGE = 1000;

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<CauldronChange> cauldronHook;
    private final SimpleHookPoint<MoistureChange> moistureHook;
    private final SimpleHookPoint<FluidLevelChange> fluidHook;
    private final SimpleHookPoint<SpongeAbsorb> spongeHook;
    private final SimpleHookPoint<SculkBloom> sculkHook;
    private final ActivatingHookPoint<CauldronChange> cauldronActive;
    private final ActivatingHookPoint<MoistureChange> moistureActive;
    private final ActivatingHookPoint<FluidLevelChange> fluidActive;
    private final ActivatingHookPoint<SpongeAbsorb> spongeActive;
    private final ActivatingHookPoint<SculkBloom> sculkActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    private final Map<ResourceKey<Level>, String> worldKeys = new ConcurrentHashMap<>();
    // Server thread only: the positions being asked about, so a change made from inside an event
    // at the same place does not ask again (ADR-070 rule 6).
    private final Set<BlockRef> asking = new HashSet<>();
    // Guarded by this.
    private boolean closed;

    ErisLevelChangeHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.cauldronHook = new SimpleHookPoint<>("block.cauldron", logger);
        this.moistureHook = new SimpleHookPoint<>("block.moisture", logger);
        this.fluidHook = new SimpleHookPoint<>("block.fluidLevel", logger);
        this.spongeHook = new SimpleHookPoint<>("block.sponge", logger);
        this.sculkHook = new SimpleHookPoint<>("block.sculkBloom", logger);
        this.cauldronActive = new ActivatingHookPoint<>(cauldronHook, this::sync);
        this.moistureActive = new ActivatingHookPoint<>(moistureHook, this::sync);
        this.fluidActive = new ActivatingHookPoint<>(fluidHook, this::sync);
        this.spongeActive = new ActivatingHookPoint<>(spongeHook, this::sync);
        this.sculkActive = new ActivatingHookPoint<>(sculkHook, this::sync);
    }

    HookPoint<CauldronChange> cauldron() {
        return cauldronActive;
    }

    HookPoint<MoistureChange> moisture() {
        return moistureActive;
    }

    HookPoint<FluidLevelChange> fluidLevel() {
        return fluidActive;
    }

    HookPoint<SpongeAbsorb> sponge() {
        return spongeActive;
    }

    HookPoint<SculkBloom> sculkBloom() {
        return sculkActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        LevelChangeMixinSupport.set(
                cauldronHook.hasSubscribers() ? this : null,
                moistureHook.hasSubscribers() ? this : null,
                fluidHook.hasSubscribers() ? this : null,
                spongeHook.hasSubscribers() ? this : null,
                sculkHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        LevelChangeMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris level change hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    private BlockRef ref(Level level, BlockPos pos) {
        return new BlockRef(
                worldKeys.computeIfAbsent(level.dimension(), key -> key.location().toString()),
                coord(pos));
    }

    private static BlockCoord coord(BlockPos pos) {
        return new BlockCoord(pos.getX(), pos.getY(), pos.getZ());
    }

    /** The state a plugin asked for, or the game's own when it left the text or it is not one. */
    private BlockState edited(String what, BlockState own, String before, String after) {
        if (after.equals(before)) {
            return own;
        }
        Optional<BlockState> state = McBlocks.parse(after);
        if (state.isPresent()) {
            return state.get();
        }
        if (failures.add(what + ".state")) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "A plugin set a block state that does not parse on "
                            + what
                            + "; the game's own state is used: "
                            + after);
        }
        return own;
    }

    /** A handler's own writes are not part of a capture of a mod or the game around this site. */
    private <E> void fire(ServerLevel level, SimpleHookPoint<E> hook, E payload) {
        boolean capturing = level.captureBlockSnapshots;
        level.captureBlockSnapshots = false;
        try {
            hook.fire(payload);
        } finally {
            level.captureBlockSnapshots = capturing;
        }
    }

    @Override
    public BlockState change(
            ServerLevel level,
            BlockPos pos,
            BlockState next,
            Entity entity,
            LevelChangeMixinSupport.Reason reason) {
        try {
            if (!cauldronHook.hasSubscribers()) {
                return next;
            }
            BlockRef at = ref(level, pos);
            if (!asking.add(at)) {
                return next;
            }
            try {
                BlockState current = level.getBlockState(pos);
                String text = McBlocks.format(next);
                CauldronChange payload =
                        new CauldronChange(
                                at,
                                current.hasProperty(LayeredCauldronBlock.LEVEL)
                                        ? current.getValue(LayeredCauldronBlock.LEVEL)
                                        : 0,
                                text,
                                // A machine's player is no player for plugins (ADR-016).
                                entity == null || entity instanceof FakePlayer
                                        ? Optional.empty()
                                        : Optional.of(bridge.entity(entity)),
                                CauldronChange.Reason.valueOf(reason.name()));
                fire(level, cauldronHook, payload);
                if (payload.cancelled() || level.getBlockState(pos) != current) {
                    return null;
                }
                return edited("CauldronLevelChangeEvent", next, text, payload.newState());
            } finally {
                asking.remove(at);
            }
        } catch (Throwable t) {
            failed("cauldron", t);
            return next;
        }
    }

    @Override
    public BlockState moisten(ServerLevel level, BlockPos pos, BlockState next) {
        try {
            if (!moistureHook.hasSubscribers()) {
                return next;
            }
            BlockRef at = ref(level, pos);
            if (!asking.add(at)) {
                return next;
            }
            try {
                BlockState current = level.getBlockState(pos);
                String text = McBlocks.format(next);
                MoistureChange payload = new MoistureChange(at, text);
                fire(level, moistureHook, payload);
                if (payload.cancelled() || level.getBlockState(pos) != current) {
                    return null;
                }
                return edited("MoistureChangeEvent", next, text, payload.newState());
            } finally {
                asking.remove(at);
            }
        } catch (Throwable t) {
            failed("moisture", t);
            return next;
        }
    }

    @Override
    public BlockState level(ServerLevel level, BlockPos pos, BlockState next) {
        try {
            if (!fluidHook.hasSubscribers()) {
                return next;
            }
            BlockRef at = ref(level, pos);
            if (!asking.add(at)) {
                return next;
            }
            try {
                BlockState current = level.getBlockState(pos);
                String text = McBlocks.format(next);
                FluidLevelChange payload = new FluidLevelChange(at, text);
                fire(level, fluidHook, payload);
                if (payload.cancelled() || level.getBlockState(pos) != current) {
                    return null;
                }
                return edited("FluidLevelChangeEvent", next, text, payload.newState());
            } finally {
                asking.remove(at);
            }
        } catch (Throwable t) {
            failed("fluidLevel", t);
            return next;
        }
    }

    /**
     * As Paper 1.21.1 build 133: the plugins see every block the sponge would take before any of
     * them is touched. A read-only run of the game's traversal finds them; after the event the
     * game's own traversal runs, held to what was asked about.
     */
    @Override
    public int absorb(ServerLevel level, BlockPos pos, LevelChangeMixinSupport.Traversal game) {
        BlockRef at;
        List<BlockPos> found = new ArrayList<>();
        BlockState sponge;
        try {
            if (!spongeHook.hasSubscribers()) {
                return game.run(game.own());
            }
            at = ref(level, pos);
            if (asking.contains(at)) {
                // The sponge's own writes, or a handler's, woke it again: the outer run decides.
                return 0;
            }
            sponge = level.getBlockState(pos);
            game.run(predicted(level, pos, sponge, found));
        } catch (Throwable t) {
            failed("sponge", t);
            return game.run(game.own());
        }
        if (found.isEmpty()) {
            return game.run(game.own());
        }
        asking.add(at);
        try {
            BlockPos origin = pos.immutable();
            Map<BlockPos, Integer> index = new HashMap<>();
            List<BlockCoord> positions = new ArrayList<>(found.size());
            for (BlockPos position : found) {
                index.put(position, positions.size());
                positions.add(coord(position));
            }
            BlockChanges changes =
                    new BlockChanges(positions, i -> McBlocks.format(dry(level, found.get(i))));
            boolean cancelled = false;
            try {
                SpongeAbsorb payload = new SpongeAbsorb(at, changes);
                if (!PromotionGuard.active()) {
                    fire(level, spongeHook, payload);
                }
                cancelled = payload.cancelled();
            } catch (Throwable t) {
                failed("sponge", t);
            }
            if (cancelled || level.getBlockState(origin) != sponge) {
                return 0;
            }
            Predicate<BlockPos> own = game.own();
            return game.run(candidate -> {
                if (candidate.equals(origin)) {
                    return true;
                }
                Integer i = index.get(candidate);
                if (i == null) {
                    return false;
                }
                if (changes.isRemoved(i)) {
                    return true;
                }
                String replacement = changes.replacement(i);
                return replacement == null
                        ? own.test(candidate)
                        : replaced(level, candidate, replacement, own);
            });
        } finally {
            asking.remove(at);
        }
    }

    /** A plugin's state for one block, written instead of what the sponge would do there. */
    private boolean replaced(
            ServerLevel level, BlockPos pos, String text, Predicate<BlockPos> own) {
        Optional<BlockState> state = McBlocks.parse(text);
        if (state.isEmpty() || state.get() == dry(level, pos)) {
            return own.test(pos);
        }
        BlockState old = level.getBlockState(pos);
        // As Paper: only a water plant that gives way to air drops what it holds.
        if (state.get().isAir() && isWaterPlant(old)) {
            BlockEntity entity = old.hasBlockEntity() ? level.getBlockEntity(pos) : null;
            Block.dropResources(old, level, pos, entity);
        }
        level.setBlock(pos, state.get(), 3);
        return true;
    }

    /** The plants the sponge takes by breaking them. */
    private static boolean isWaterPlant(BlockState state) {
        return state.is(Blocks.KELP)
                || state.is(Blocks.KELP_PLANT)
                || state.is(Blocks.SEAGRASS)
                || state.is(Blocks.TALL_SEAGRASS);
    }

    /** What the sponge leaves at {@code pos}: a waterlogged block dry, everything else air. */
    private static BlockState dry(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        if (state.hasProperty(BlockStateProperties.WATERLOGGED)
                && state.getValue(BlockStateProperties.WATERLOGGED)) {
            return state.setValue(BlockStateProperties.WATERLOGGED, false);
        }
        return Blocks.AIR.defaultBlockState();
    }

    /** The sponge's test without its writes: the same blocks, each noted. */
    private static Predicate<BlockPos> predicted(
            ServerLevel level, BlockPos origin, BlockState sponge, List<BlockPos> found) {
        return candidate -> {
            if (candidate.equals(origin)) {
                return true;
            }
            BlockState state = level.getBlockState(candidate);
            if (!sponge.canBeHydrated(level, origin, level.getFluidState(candidate), candidate)) {
                return false;
            }
            Block block = state.getBlock();
            if (block instanceof BucketPickup
                    || block instanceof LiquidBlock
                    || isWaterPlant(state)) {
                found.add(candidate.immutable());
                return true;
            }
            return false;
        };
    }

    @Override
    public int bloom(ServerLevel level, BlockPos pos, int charge) {
        try {
            if (!sculkHook.hasSubscribers()) {
                return charge;
            }
            BlockRef at = ref(level, pos);
            if (!asking.add(at)) {
                return charge;
            }
            try {
                SculkBloom payload = new SculkBloom(at, charge);
                fire(level, sculkHook, payload);
                if (payload.cancelled()) {
                    return -1;
                }
                return payload.charge() == charge ? charge : Math.min(payload.charge(), MAX_CHARGE);
            } finally {
                asking.remove(at);
            }
        } catch (Throwable t) {
            failed("sculkBloom", t);
            return charge;
        }
    }
}
