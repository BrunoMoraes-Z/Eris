// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ExplosionPrime;
import dev.brms.eris.bridge.FireworkExplode;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.Knockback;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerVelocity;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.mc1211.platform.BlastMixinSupport;
import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * The blast and push hooks of ADR-071 track B3, decided at the action site by the Mixins, after
 * every mod. A site's switch ({@link BlastMixinSupport}) is on only while a plugin listens. {@link
 * ErisCombatHooks} serves them.
 */
final class ErisBlastHooks
        implements BlastMixinSupport.Prime,
                BlastMixinSupport.Firework,
                BlastMixinSupport.Push,
                BlastMixinSupport.Velocity {

    private final ErisGameBridge bridge;
    private final System.Logger logger;
    private final SimpleHookPoint<ExplosionPrime> primeHook;
    private final SimpleHookPoint<FireworkExplode> fireworkHook;
    private final SimpleHookPoint<Knockback> knockbackHook;
    private final SimpleHookPoint<PlayerVelocity> velocityHook;
    private final ActivatingHookPoint<ExplosionPrime> primeActive;
    private final ActivatingHookPoint<FireworkExplode> fireworkActive;
    private final ActivatingHookPoint<Knockback> knockbackActive;
    private final ActivatingHookPoint<PlayerVelocity> velocityActive;
    private final Set<String> failures = ConcurrentHashMap.newKeySet();
    // Server thread only: the entities being asked about, so a handler that pushes or primes the
    // same entity from inside its event is not asked again (ADR-070 rule 6).
    private final Set<Entity> asking = new HashSet<>();
    private final Set<Entity> askingPush = new HashSet<>();
    private final Set<Entity> askingVelocity = new HashSet<>();
    // Guarded by this.
    private boolean closed;

    ErisBlastHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.logger = logger;
        this.primeHook = new SimpleHookPoint<>("entity.explosionPrime", logger);
        this.fireworkHook = new SimpleHookPoint<>("entity.fireworkExplode", logger);
        this.knockbackHook = new SimpleHookPoint<>("entity.knockback", logger);
        this.velocityHook = new SimpleHookPoint<>("entity.velocity", logger);
        this.primeActive = new ActivatingHookPoint<>(primeHook, this::sync);
        this.fireworkActive = new ActivatingHookPoint<>(fireworkHook, this::sync);
        this.knockbackActive = new ActivatingHookPoint<>(knockbackHook, this::sync);
        this.velocityActive = new ActivatingHookPoint<>(velocityHook, this::sync);
    }

    HookPoint<ExplosionPrime> explosionPrime() {
        return primeActive;
    }

    HookPoint<FireworkExplode> fireworkExplode() {
        return fireworkActive;
    }

    HookPoint<Knockback> knockback() {
        return knockbackActive;
    }

    HookPoint<PlayerVelocity> velocity() {
        return velocityActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        BlastMixinSupport.set(
                primeHook.hasSubscribers() ? this : null,
                fireworkHook.hasSubscribers() ? this : null,
                knockbackHook.hasSubscribers() ? this : null,
                velocityHook.hasSubscribers() ? this : null);
    }

    synchronized void close() {
        closed = true;
        BlastMixinSupport.clear(this);
    }

    private void failed(String what, Throwable t) {
        if (failures.add(what)) {
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris blast hook '"
                            + what
                            + "' failed and was skipped (the game goes on): "
                            + t);
        }
    }

    /** A handler's own writes are not part of a capture of a mod or the game around this site. */
    private <E> void fire(Level level, SimpleHookPoint<E> hook, E payload) {
        ServerLevel server = (ServerLevel) level;
        boolean capturing = server.captureBlockSnapshots;
        server.captureBlockSnapshots = false;
        try {
            hook.fire(payload);
        } finally {
            server.captureBlockSnapshots = capturing;
        }
    }

    @Override
    public BlastMixinSupport.Blast prime(Entity entity, float radius, boolean fire) {
        try {
            if (!primeHook.hasSubscribers() || !asking.add(entity)) {
                return BlastMixinSupport.Blast.UNCHANGED;
            }
            try {
                ExplosionPrime payload = new ExplosionPrime(bridge.entity(entity), radius, fire);
                if (!PromotionGuard.active()) {
                    fire(entity.level(), primeHook, payload);
                }
                return payload.cancelled()
                        ? null
                        : new BlastMixinSupport.Blast(
                                payload.radius(),
                                payload.fire(),
                                payload.radius() != radius,
                                payload.fire() != fire);
            } finally {
                asking.remove(entity);
            }
        } catch (Throwable t) {
            failed("explosionPrime", t);
            return BlastMixinSupport.Blast.UNCHANGED;
        }
    }

    @Override
    public boolean refused(Entity rocket) {
        try {
            if (!fireworkHook.hasSubscribers() || PromotionGuard.active() || !asking.add(rocket)) {
                return false;
            }
            try {
                FireworkExplode payload = new FireworkExplode(bridge.entity(rocket));
                fire(rocket.level(), fireworkHook, payload);
                return payload.cancelled();
            } finally {
                asking.remove(rocket);
            }
        } catch (Throwable t) {
            failed("fireworkExplode", t);
            return false;
        }
    }

    @Override
    public Vec3 push(
            Entity entity,
            Entity direct,
            Entity attacker,
            Knockback.Cause cause,
            double force,
            Vec3 vector) {
        try {
            // A machine's player is pushed without a question (ADR-016).
            if (!knockbackHook.hasSubscribers()
                    || entity instanceof FakePlayer
                    || !askingPush.add(entity)) {
                return vector;
            }
            try {
                Vec3d built = new Vec3d(vector.x, vector.y, vector.z);
                Knockback payload =
                        new Knockback(
                                bridge.entity(entity),
                                optional(direct),
                                optional(attacker),
                                cause,
                                force,
                                built);
                if (!PromotionGuard.active()) {
                    fire(entity.level(), knockbackHook, payload);
                }
                if (payload.cancelled()) {
                    return null;
                }
                Vec3d left = payload.vector();
                return left.equals(built) ? vector : new Vec3(left.x(), left.y(), left.z());
            } finally {
                askingPush.remove(entity);
            }
        } catch (Throwable t) {
            failed("knockback", t);
            return vector;
        }
    }

    private Optional<dev.brms.eris.bridge.EntityBridge> optional(Entity entity) {
        if (entity == null) {
            return Optional.empty();
        }
        // The owner of primed TNT may have left: asking about them must not store a player again.
        if (entity instanceof ServerPlayer player) {
            return Optional.of(bridge.ownerPlayer(player));
        }
        return Optional.of(bridge.entity(entity));
    }

    @Override
    public boolean send(ServerPlayer player, Vec3 shown) {
        try {
            // A machine's player is no player for plugins (ADR-016). One still joining or already
            // gone has no one to send to.
            if (!velocityHook.hasSubscribers()
                    || player instanceof FakePlayer
                    || player.connection == null
                    || !askingVelocity.add(player)) {
                return true;
            }
            try {
                if (!(bridge.entity(player) instanceof PlayerBridge view)) {
                    return true;
                }
                Vec3d built = new Vec3d(shown.x, shown.y, shown.z);
                PlayerVelocity payload = new PlayerVelocity(view, built);
                fire(player.level(), velocityHook, payload);
                if (payload.cancelled()) {
                    return false;
                }
                Vec3d left = payload.velocity();
                if (!left.equals(built)) {
                    player.setDeltaMovement(left.x(), left.y(), left.z());
                }
                return true;
            } finally {
                askingVelocity.remove(player);
            }
        } catch (Throwable t) {
            failed("velocity", t);
            return true;
        }
    }
}
