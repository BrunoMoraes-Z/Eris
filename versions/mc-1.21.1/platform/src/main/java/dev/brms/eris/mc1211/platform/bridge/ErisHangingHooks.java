// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockSide;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HangingBreak;
import dev.brms.eris.bridge.HangingPlace;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.ObjectDamage;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.HangingMixinSupport;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.HangingEntity;

/**
 * The hanging and object damage hooks of ADR-039, decided at the action site by the hanging Mixins
 * after every mod had its say, so a cancel is final. Each site's switch ({@link
 * HangingMixinSupport}) is on only while a plugin listens to its event.
 */
final class ErisHangingHooks
        implements HangingMixinSupport.Place,
                HangingMixinSupport.Break,
                HangingMixinSupport.Damage {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<HangingPlace> placeHook;
    private final SimpleHookPoint<HangingBreak> breakHook;
    private final SimpleHookPoint<ObjectDamage> damageHook;
    private final ActivatingHookPoint<HangingPlace> placeActive;
    private final ActivatingHookPoint<HangingBreak> breakActive;
    private final ActivatingHookPoint<ObjectDamage> damageActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Guarded by this.
    private boolean closed;

    ErisHangingHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.placeHook = new SimpleHookPoint<>("entity.hangingPlace", logger);
        this.breakHook = new SimpleHookPoint<>("entity.hangingBreak", logger);
        this.damageHook = new SimpleHookPoint<>("entity.objectDamage", logger);
        this.placeActive = new ActivatingHookPoint<>(placeHook, this::sync);
        this.breakActive = new ActivatingHookPoint<>(breakHook, this::sync);
        this.damageActive = new ActivatingHookPoint<>(damageHook, this::sync);
    }

    HookPoint<HangingPlace> place() {
        return placeActive;
    }

    HookPoint<HangingBreak> breaking() {
        return breakActive;
    }

    HookPoint<ObjectDamage> damage() {
        return damageActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        HangingMixinSupport.set(
                placeHook.hasSubscribers() ? this : null,
                breakHook.hasSubscribers() ? this : null,
                damageHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        HangingMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris hanging hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    @Override
    public boolean placeRefused(
            ServerPlayer player,
            HangingEntity hanging,
            BlockPos support,
            Direction face,
            InteractionHand hand) {
        try {
            if (!placeHook.hasSubscribers()) {
                return false;
            }
            HangingPlace payload =
                    new HangingPlace(
                            bridge.wrap(player),
                            bridge.entity(hanging),
                            player.level().dimension().location().toString(),
                            new BlockCoord(support.getX(), support.getY(), support.getZ()),
                            side(face),
                            hand == InteractionHand.OFF_HAND);
            placeHook.fire(payload);
            return payload.cancelled();
        } catch (Throwable t) {
            failed("place", t);
            return false;
        }
    }

    @Override
    public boolean breakRefused(Entity entity, HangingBreak.Cause cause, Entity remover) {
        try {
            if (!breakHook.hasSubscribers()) {
                return false;
            }
            HangingBreak payload = new HangingBreak(bridge.entity(entity), cause, wrap(remover));
            PromotionGuard.fire(breakHook, payload);
            // A listener that removed the entity itself leaves the game nothing to break.
            return payload.cancelled() || entity.isRemoved();
        } catch (Throwable t) {
            failed("break", t);
            return false;
        }
    }

    @Override
    public boolean damageRefused(Entity victim, DamageSource source, float amount) {
        try {
            if (!damageHook.hasSubscribers()) {
                return false;
            }
            ObjectDamage payload =
                    new ObjectDamage(
                            bridge.entity(victim),
                            source.typeHolder()
                                    .unwrapKey()
                                    .map(key -> key.location().toString())
                                    .orElse("unknown"),
                            wrap(source.getDirectEntity()),
                            wrap(source.getEntity()),
                            amount);
            PromotionGuard.fire(damageHook, payload);
            return payload.cancelled() || victim.isRemoved();
        } catch (Throwable t) {
            failed("damage", t);
            return false;
        }
    }

    private Optional<EntityBridge> wrap(Entity entity) {
        return entity == null ? Optional.empty() : Optional.of(bridge.entity(entity));
    }

    private static BlockSide side(Direction direction) {
        return switch (direction) {
            case DOWN -> BlockSide.DOWN;
            case UP -> BlockSide.UP;
            case NORTH -> BlockSide.NORTH;
            case SOUTH -> BlockSide.SOUTH;
            case WEST -> BlockSide.WEST;
            case EAST -> BlockSide.EAST;
        };
    }
}
