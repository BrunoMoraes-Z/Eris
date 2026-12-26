// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.mojang.datafixers.util.Either;
import dev.brms.eris.bridge.BedEnter;
import dev.brms.eris.bridge.BedLeave;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ItemConsume;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Tri;
import dev.brms.eris.mc1211.platform.PlayerActionMixinSupport;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * The consume and bed hooks of ADR-043 (sections 4 and 5), decided at the action site after every
 * mod had its say, so a cancel is final. Each switch ({@link PlayerActionMixinSupport}) is on only
 * while a plugin listens to its event.
 */
final class ErisPlayerActionHooks
        implements PlayerActionMixinSupport.Consume, PlayerActionMixinSupport.Beds {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<ItemConsume> consumeHook;
    private final SimpleHookPoint<BedEnter> enterHook;
    private final SimpleHookPoint<BedLeave> leaveHook;
    private final ActivatingHookPoint<ItemConsume> consumeActive;
    private final ActivatingHookPoint<BedEnter> enterActive;
    private final ActivatingHookPoint<BedLeave> leaveActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisPlayerActionHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.consumeHook = new SimpleHookPoint<>("player.consume", logger);
        this.enterHook = new SimpleHookPoint<>("player.bedEnter", logger);
        this.leaveHook = new SimpleHookPoint<>("player.bedLeave", logger);
        this.consumeActive = new ActivatingHookPoint<>(consumeHook, this::sync);
        this.enterActive = new ActivatingHookPoint<>(enterHook, this::sync);
        this.leaveActive = new ActivatingHookPoint<>(leaveHook, this::sync);
    }

    HookPoint<ItemConsume> consume() {
        return consumeActive;
    }

    HookPoint<BedEnter> bedEnter() {
        return enterActive;
    }

    HookPoint<BedLeave> bedLeave() {
        return leaveActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        PlayerActionMixinSupport.set(
                consumeHook.hasSubscribers() ? this : null,
                enterHook.hasSubscribers() ? this : null,
                leaveHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        PlayerActionMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }

    @Override
    public PlayerActionMixinSupport.Meal ask(
            ServerPlayer player, ItemStack stack, boolean offHand) {
        try {
            if (!consumeHook.hasSubscribers()) {
                return null;
            }
            ItemConsume payload =
                    new ItemConsume(
                            bridge.wrap(player),
                            offHand,
                            () -> bridge.itemCodec().snapshot(stack.copy()));
            consumeHook.fire(payload);
            if (payload.cancelled()) {
                return new PlayerActionMixinSupport.Meal(true, null, null);
            }
            ItemStack used =
                    payload.itemEdited() ? bridge.itemCodec().toStack(payload.item()) : null;
            ItemStack replacement =
                    payload.replacement().isPresent()
                            ? bridge.itemCodec().toStack(payload.replacement().get())
                            : null;
            return used == null && replacement == null
                    ? null
                    : new PlayerActionMixinSupport.Meal(false, used, replacement);
        } catch (Throwable t) {
            failed("consume", t);
            return null;
        }
    }

    @Override
    public Either<Player.BedSleepingProblem, Unit> enter(
            ServerPlayer player,
            BlockPos bed,
            Either<Player.BedSleepingProblem, Unit> result,
            Either<Player.BedSleepingProblem, Unit> vanilla) {
        try {
            Player.BedSleepingProblem problem = result.left().orElse(null);
            // As on Paper, nothing fires for a player who is already asleep or dead.
            if (problem == Player.BedSleepingProblem.OTHER_PROBLEM || !enterHook.hasSubscribers()) {
                return result;
            }
            BedEnter payload =
                    new BedEnter(bridge.wrap(player), ref(player, bed), BedResults.of(problem));
            enterHook.fire(payload);
            Tri use = payload.use();
            if (use == Tri.FALSE) {
                return Either.left(Player.BedSleepingProblem.OTHER_PROBLEM);
            }
            // A plugin's allow overrides the game's refusal, never one a mod made.
            if (use == Tri.TRUE && problem != null && problem == vanilla.left().orElse(null)) {
                return Either.right(Unit.INSTANCE);
            }
            return result;
        } catch (Throwable t) {
            failed("bed enter", t);
            return result;
        }
    }

    @Override
    public boolean stay(ServerPlayer player) {
        try {
            if (!leaveHook.hasSubscribers()) {
                return false;
            }
            BlockPos bed = player.getSleepingPos().orElse(player.blockPosition());
            BedLeave payload = new BedLeave(bridge.wrap(player), ref(player, bed));
            leaveHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("bed leave", t);
            return false;
        }
    }

    private static BlockRef ref(ServerPlayer player, BlockPos at) {
        return new BlockRef(
                player.level().dimension().location().toString(),
                new BlockCoord(at.getX(), at.getY(), at.getZ()));
    }
}
