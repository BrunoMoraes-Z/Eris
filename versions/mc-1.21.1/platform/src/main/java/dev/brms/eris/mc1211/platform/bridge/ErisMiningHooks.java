// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockDamage;
import dev.brms.eris.bridge.BlockDamageAbort;
import dev.brms.eris.bridge.BlockDestroy;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.LiveStack;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.BlockDamageMixinSupport;
import dev.brms.eris.mc1211.platform.BlockDestroyMixinSupport;
import dev.brms.eris.mc1211.platform.BoneMealSupport;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.enchantment.EnchantmentHelper;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

/**
 * Block destruction without a player and the start of mining (ADR-067). Each handler is installed
 * only while a plugin listens. Both are decided after every mod and have no veto key.
 *
 * <p>A caller that asked for no drops keeps its way: a cancel and {@code setWillDrop(true)} are
 * ignored. Such callers, mod wrenches among them, hand out the items themselves and do not look at
 * the answer, so either would duplicate them.
 *
 * <p>A destroy inside a growth trial (ADR-064: a planted huge fungus destroys what stands in its
 * way) is not asked: the trial is taken back and asked as a whole. The experience a plugin set is
 * written to the {@code BlockDropsEvent} of the same destroy.
 */
final class ErisMiningHooks
        implements BlockDestroyMixinSupport.Handler,
                BlockDamageMixinSupport.Handler,
                BlockDamageMixinSupport.Aborts {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<BlockDestroy> destroyHook;
    private final SimpleHookPoint<BlockDamage> damageHook;
    private final ActivatingHookPoint<BlockDestroy> destroyActive;
    private final ActivatingHookPoint<BlockDamage> damageActive;
    private final SimpleHookPoint<BlockDamageAbort> abortHook;
    private final ActivatingHookPoint<BlockDamageAbort> abortActive;
    private final Consumer<BlockDropsEvent> dropsListener = this::onDrops;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean destroyOn;
    private boolean closed;

    ErisMiningHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.destroyHook = new SimpleHookPoint<>("block.destroy", logger);
        this.damageHook = new SimpleHookPoint<>("block.damage", logger);
        this.destroyActive = new ActivatingHookPoint<>(destroyHook, this::sync);
        this.damageActive = new ActivatingHookPoint<>(damageHook, this::sync);
        this.abortHook = new SimpleHookPoint<>("block.damageAbort", logger);
        this.abortActive = new ActivatingHookPoint<>(abortHook, this::sync);
    }

    HookPoint<BlockDestroy> destroy() {
        return destroyActive;
    }

    HookPoint<BlockDamage> damage() {
        return damageActive;
    }

    HookPoint<BlockDamageAbort> damageAbort() {
        return abortActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        boolean wantDestroy = destroyHook.hasSubscribers();
        if (wantDestroy && !destroyOn) {
            NeoForge.EVENT_BUS.addListener(
                    EventPriority.LOWEST, BlockDropsEvent.class, dropsListener);
            BlockDestroyMixinSupport.handler(this);
        } else if (!wantDestroy && destroyOn) {
            NeoForge.EVENT_BUS.unregister(dropsListener);
            BlockDestroyMixinSupport.clear(this);
        }
        destroyOn = wantDestroy;
        if (damageHook.hasSubscribers()) {
            BlockDamageMixinSupport.handler(this);
        } else {
            BlockDamageMixinSupport.clear(this);
        }
        if (abortHook.hasSubscribers()) {
            BlockDamageMixinSupport.aborts(this);
        } else {
            BlockDamageMixinSupport.clearAborts(this);
        }
    }

    synchronized void close() {
        closed = true;
        if (destroyOn) {
            NeoForge.EVENT_BUS.unregister(dropsListener);
            destroyOn = false;
        }
        BlockDestroyMixinSupport.clear(this);
        BlockDamageMixinSupport.clear(this);
        BlockDamageMixinSupport.clearAborts(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris block hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    private static BlockRef ref(ServerLevel level, BlockPos pos) {
        return new BlockRef(
                level.dimension().location().toString(),
                new BlockCoord(pos.getX(), pos.getY(), pos.getZ()));
    }

    @Override
    public boolean refused(
            ServerLevel level, BlockPos pos, BlockState state, boolean drop, Entity entity) {
        boolean entered = false;
        try {
            if (!destroyHook.hasSubscribers()
                    || BoneMealSupport.holding()
                    || !(entered =
                            BridgeReentry.enter(
                                    BridgeReentry.Kind.BLOCK_DESTROY, level, pos.asLong()))) {
                return false;
            }
            String destroyed = McBlocks.format(state);
            BlockDestroy payload =
                    new BlockDestroy(
                            ref(level, pos),
                            destroyed,
                            McBlocks.format(level.getFluidState(pos).createLegacyBlock()),
                            drop,
                            () -> experience(level, pos, state, entity));
            // The position may be a mutable one the handlers move on.
            BlockPos at = pos.immutable();
            // What a handler writes is its own, not part of a mod's capture around this.
            boolean capturing = level.captureBlockSnapshots;
            level.captureBlockSnapshots = false;
            try {
                PromotionGuard.fire(destroyHook, payload);
            } finally {
                level.captureBlockSnapshots = capturing;
            }
            // Without drops asked for, the caller has the items already (ADR-067): a refusal or
            // added drops would double them.
            boolean refused = drop && payload.cancelled();
            boolean dropping = drop && payload.dropItems();
            if (refused) {
                return true;
            }
            BlockState effect = effect(state, destroyed, payload.effectState());
            // A negative amount drops nothing, and NeoForge's event refuses it.
            int exp = payload.expEdited() && dropping ? Math.max(0, payload.exp()) : -1;
            if (effect != state || !payload.playEffect() || dropping != drop || exp >= 0) {
                BlockDestroyMixinSupport.note(
                        level, at, state, effect, payload.playEffect(), dropping, exp);
            }
            return false;
        } catch (Throwable t) {
            failed("destroy", t);
            return false;
        } finally {
            if (entered) {
                BridgeReentry.exit();
            }
        }
    }

    private BlockState effect(BlockState state, String destroyed, String wanted) {
        if (wanted.equals(destroyed)) {
            return state;
        }
        Optional<BlockState> parsed = McBlocks.parse(wanted);
        if (parsed.isPresent()) {
            return parsed.get();
        }
        if (failures.add("destroy.effect")) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "A plugin set an effect block on BlockDestroyEvent that does not parse; the"
                            + " destroyed block's own effect is used: "
                            + wanted);
        }
        return state;
    }

    /** As {@code BlockDropsEvent} computes it, which gets no tool from {@code destroyBlock}. */
    private static int experience(
            ServerLevel level, BlockPos pos, BlockState state, Entity entity) {
        BlockEntity blockEntity = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        return EnchantmentHelper.processBlockExperience(
                level,
                ItemStack.EMPTY,
                state.getExpDrop(level, pos, blockEntity, entity, ItemStack.EMPTY));
    }

    private void onDrops(BlockDropsEvent event) {
        try {
            BlockDestroyMixinSupport.Note note =
                    BlockDestroyMixinSupport.of(event.getLevel(), event.getPos());
            if (note == null) {
                return;
            }
            int set = note.takeExperience(event.getState());
            if (set >= 0) {
                event.setDroppedExperience(set);
            }
        } catch (Throwable t) {
            failed("destroyDrops", t);
        }
    }

    @Override
    public float damaged(ServerPlayer player, BlockPos pos, Direction face, float progress) {
        try {
            if (!damageHook.hasSubscribers() || player instanceof FakePlayer) {
                return progress;
            }
            ServerLevel level = player.serverLevel();
            if (!level.getServer().isSameThread()) {
                return progress;
            }
            var wrapped = bridge.wrap(player);
            LiveStack item = wrapped.inventory().live(player.getInventory().selected);
            BlockDamage payload =
                    new BlockDamage(
                            wrapped,
                            ref(level, pos),
                            McBlocks.format(level.getBlockState(pos)),
                            BlockSide.valueOf(face.name()),
                            item != null ? item : McLiveStack.emptyHand(bridge),
                            progress >= 1.0F);
            damageHook.fire(payload);
            if (payload.cancelled()) {
                return Float.NaN;
            }
            // Paper sets the progress to 2; false leaves an insta-mine as the game had it.
            return payload.instaBreak() ? 2.0F : progress;
        } catch (Throwable t) {
            failed("damage", t);
            return progress;
        }
    }

    @Override
    public void aborted(ServerPlayer player, BlockPos pos) {
        try {
            if (!abortHook.hasSubscribers()
                    || player instanceof FakePlayer
                    || !player.server.isSameThread()) {
                return;
            }
            var wrapped = bridge.wrap(player);
            LiveStack item = wrapped.inventory().live(player.getInventory().selected);
            abortHook.fire(
                    new BlockDamageAbort(
                            wrapped,
                            ref(player.serverLevel(), pos.immutable()),
                            item != null ? item : McLiveStack.emptyHand(bridge)));
        } catch (Throwable t) {
            failed("damageAbort", t);
        }
    }
}
