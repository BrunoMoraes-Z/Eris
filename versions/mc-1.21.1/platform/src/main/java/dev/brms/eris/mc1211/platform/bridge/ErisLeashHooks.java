// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityLeash;
import dev.brms.eris.bridge.EntityUnleash;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.LeashMixinSupport;
import java.util.Optional;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;

/** The leash hooks (ADR-071 track B1), fired by the leash Mixins. All on the server thread. */
final class ErisLeashHooks implements LeashMixinSupport.Leash, LeashMixinSupport.Unleash {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<EntityLeash> leash;
    private final SimpleHookPoint<EntityUnleash> unleash;
    private final ActivatingHookPoint<EntityLeash> leashActive;
    private final ActivatingHookPoint<EntityUnleash> unleashActive;
    private boolean failed;
    // Guarded by this.
    private boolean closed;

    ErisLeashHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.leash = new SimpleHookPoint<>("entity.leash", logger);
        this.unleash = new SimpleHookPoint<>("entity.unleash", logger);
        this.leashActive = new ActivatingHookPoint<>(leash, this::sync);
        this.unleashActive = new ActivatingHookPoint<>(unleash, this::sync);
    }

    HookPoint<EntityLeash> leash() {
        return leashActive;
    }

    HookPoint<EntityUnleash> unleash() {
        return unleashActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        if (leash.hasSubscribers()) {
            LeashMixinSupport.setLeash(this);
        } else {
            LeashMixinSupport.clearLeash(this);
        }
        if (unleash.hasSubscribers()) {
            LeashMixinSupport.setUnleash(this);
        } else {
            LeashMixinSupport.clearUnleash(this);
        }
    }

    synchronized void close() {
        closed = true;
        LeashMixinSupport.clearLeash(this);
        LeashMixinSupport.clearUnleash(this);
    }

    @Override
    public boolean leashes(Entity entity, Entity holder, ServerPlayer player, boolean offHand) {
        try {
            if (!leash.hasSubscribers()) {
                return true;
            }
            EntityLeash event =
                    new EntityLeash(
                            bridge.entity(entity),
                            bridge.entity(holder),
                            bridge.wrap(player),
                            offHand);
            leash.fire(event);
            return !event.cancelled();
        } catch (Throwable t) {
            failed("leash", t);
            return true;
        }
    }

    @Override
    public LeashMixinSupport.Outcome unleash(
            Entity entity,
            EntityUnleash.Reason reason,
            ServerPlayer player,
            boolean offHand,
            boolean drop) {
        try {
            if (unleash.hasSubscribers() && !PromotionGuard.active()) {
                EntityUnleash event =
                        new EntityUnleash(
                                bridge.entity(entity),
                                reason,
                                Optional.ofNullable(player).map(bridge::wrap),
                                offHand,
                                drop);
                unleash.fire(event);
                if (event.cancelled()) {
                    return LeashMixinSupport.Outcome.REFUSED;
                }
                drop = event.dropLeash();
            }
        } catch (Throwable t) {
            failed("unleash", t);
        }
        return drop ? LeashMixinSupport.Outcome.DROP : LeashMixinSupport.Outcome.KEEP;
    }

    private void failed(String what, Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris " + what + " hook failed and was skipped (the game goes on): " + t);
        }
    }
}
