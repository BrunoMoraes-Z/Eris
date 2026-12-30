// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.event.entity.EntityKnockbackByEntityEvent;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.ExplosionPrime;
import dev.brms.eris.bridge.FireworkExplode;
import dev.brms.eris.bridge.Knockback;
import dev.brms.eris.bridge.PlayerVelocity;
import dev.brms.eris.bridge.Vec3d;
import io.papermc.paper.event.entity.EntityKnockbackEvent;
import io.papermc.paper.event.entity.EntityPushedByEntityAttackEvent;
import java.util.Optional;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Firework;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.entity.ExplosionPrimeEvent;
import org.bukkit.event.entity.FireworkExplodeEvent;
import org.bukkit.event.player.PlayerVelocityEvent;
import org.bukkit.util.Vector;

/**
 * {@code ExplosionPrimeEvent}, {@code FireworkExplodeEvent}, the knockback events and {@code
 * PlayerVelocityEvent} (ADR-071 track B3). A value a plugin left is written back only when it
 * differs from what the event was built with, so the game keeps its exact numbers.
 */
@SuppressWarnings("removal") // Bukkit's knockback events are deprecated; Paper still fires them.
final class BlastEvents {

    private final ErisServer server;
    private final ErisPluginManager manager;

    BlastEvents(ErisServer server, ErisPluginManager manager) {
        this.server = server;
        this.manager = manager;
    }

    private Entity entity(EntityBridge bridge) {
        return server.objects().entity(bridge);
    }

    private Entity entity(Optional<EntityBridge> bridge) {
        return bridge.map(this::entity).orElse(null);
    }

    void onPrime(ExplosionPrime hook) {
        if (!manager.hasListeners(ExplosionPrimeEvent.class)) {
            return;
        }
        ExplosionPrimeEvent event =
                new ExplosionPrimeEvent(entity(hook.entity()), hook.radius(), hook.fire());
        manager.callEvent(event);
        hook.radius(event.getRadius());
        hook.fire(event.getFire());
        hook.cancelled(event.isCancelled());
    }

    void onFirework(FireworkExplode hook) {
        if (!manager.hasListeners(FireworkExplodeEvent.class)
                || !(entity(hook.firework()) instanceof Firework firework)) {
            return;
        }
        FireworkExplodeEvent event = new FireworkExplodeEvent(firework);
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
    }

    void onKnockback(Knockback hook) {
        if (hook.cause() == Knockback.Cause.PUSH) {
            onPush(hook);
        } else if (entity(hook.entity()) instanceof LivingEntity living) {
            onKnockback(hook, living);
        }
    }

    private void onPush(Knockback hook) {
        Entity pusher = entity(hook.attacker());
        if (pusher == null || !manager.hasListeners(EntityPushedByEntityAttackEvent.class)) {
            return;
        }
        Vector built = vector(hook.vector());
        EntityPushedByEntityAttackEvent event =
                new EntityPushedByEntityAttackEvent(
                        entity(hook.entity()),
                        EntityKnockbackEvent.Cause.PUSH,
                        pusher,
                        built.clone());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        write(hook, built, event.getKnockback());
    }

    /**
     * As Paper's {@code callEntityKnockbackEvent}: Bukkit's event first, with the pushing entity
     * and the final velocity, then Paper's with the responsible entity and the change of velocity,
     * which starts from what the first one left, its cancellation included. Paper's has the last
     * word.
     */
    private void onKnockback(Knockback hook, LivingEntity living) {
        Vector built = vector(hook.vector());
        Vector raw = built;
        boolean cancelled = false;
        if (manager.hasListeners(org.bukkit.event.entity.EntityKnockbackEvent.class)) {
            var cause =
                    org.bukkit.event.entity.EntityKnockbackEvent.KnockbackCause.valueOf(
                            hook.cause().name());
            Vector original = living.getVelocity();
            Vector sum = original.clone().add(built);
            Entity direct = entity(hook.direct());
            org.bukkit.event.entity.EntityKnockbackEvent event =
                    direct == null
                            ? new org.bukkit.event.entity.EntityKnockbackEvent(
                                    living, cause, hook.force(), built.clone(), sum.clone())
                            : new org.bukkit.event.entity.EntityKnockbackByEntityEvent(
                                    living,
                                    direct,
                                    cause,
                                    hook.force(),
                                    built.clone(),
                                    sum.clone());
            manager.callEvent(event);
            cancelled = event.isCancelled();
            Vector left = event.getFinalKnockback();
            if (!same(left, sum)) {
                raw = left.clone().subtract(original);
            }
        }
        if (!manager.hasListeners(EntityKnockbackEvent.class)) {
            hook.cancelled(cancelled);
            write(hook, built, raw);
            return;
        }
        Entity attacker = entity(hook.attacker());
        EntityKnockbackEvent.Cause cause = EntityKnockbackEvent.Cause.valueOf(hook.cause().name());
        EntityKnockbackEvent event =
                attacker == null
                        ? new EntityKnockbackEvent(living, cause, raw.clone())
                        : new EntityKnockbackByEntityEvent(
                                living, attacker, cause, (float) hook.force(), raw.clone());
        event.setCancelled(cancelled);
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        write(hook, built, event.getKnockback());
    }

    void onVelocity(PlayerVelocity hook) {
        if (!manager.hasListeners(PlayerVelocityEvent.class)
                || !(entity(hook.player()) instanceof Player player)) {
            return;
        }
        Vector built = vector(hook.velocity());
        PlayerVelocityEvent event = new PlayerVelocityEvent(player, built.clone());
        manager.callEvent(event);
        hook.cancelled(event.isCancelled());
        Vector left = event.getVelocity();
        if (!built.equals(left) && finite(left)) {
            hook.velocity(new Vec3d(left.getX(), left.getY(), left.getZ()));
        }
    }

    private static Vector vector(Vec3d value) {
        return new Vector(value.x(), value.y(), value.z());
    }

    /** Exact, unlike {@code Vector#equals}: a tiny edit counts, and an untouched value is exact. */
    private static boolean same(Vector a, Vector b) {
        return a.getX() == b.getX() && a.getY() == b.getY() && a.getZ() == b.getZ();
    }

    private static boolean finite(Vector value) {
        return Double.isFinite(value.getX())
                && Double.isFinite(value.getY())
                && Double.isFinite(value.getZ());
    }

    private static void write(Knockback hook, Vector built, Vector left) {
        if (!same(built, left) && finite(left)) {
            hook.vector(new Vec3d(left.getX(), left.getY(), left.getZ()));
        }
    }
}
