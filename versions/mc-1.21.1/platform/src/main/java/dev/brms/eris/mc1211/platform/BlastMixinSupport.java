// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.Knockback;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.decoration.BlockAttachedEntity;
import net.minecraft.world.entity.projectile.windcharge.AbstractWindCharge;
import net.minecraft.world.phys.Vec3;

/**
 * Entry of the explosion prime, firework, knockback and velocity Mixins into the bridge (ADR-071
 * track B3). Each hook switch is one volatile handler field, null unless a plugin listens, so a
 * site costs one volatile read without plugins. A handler never throws.
 */
public final class BlastMixinSupport {

    /**
     * What a plugin changed of an explosion. What it left stays what the game, or a mod's own
     * wrapper or argument change, passes to the explosion.
     */
    public record Blast(float radius, boolean fire, boolean newRadius, boolean newFire) {

        /** An explosion no plugin changed. */
        public static final Blast UNCHANGED = new Blast(0, false, false, false);

        public float radiusOr(float own) {
            return newRadius ? radius : own;
        }

        public boolean fireOr(boolean own) {
            return newFire ? fire : own;
        }
    }

    public interface Prime {
        /** Null when a plugin refused the explosion. */
        Blast prime(Entity entity, float radius, boolean fire);
    }

    public interface Firework {
        boolean refused(Entity firework);
    }

    public interface Push {
        /**
         * {@code vector} is the change of velocity the game is about to apply. Returns null when a
         * plugin refused it, {@code vector} itself when it left it, else the plugin's.
         */
        Vec3 push(
                Entity entity,
                Entity direct,
                Entity attacker,
                Knockback.Cause cause,
                double force,
                Vec3 vector);
    }

    public interface Velocity {
        /**
         * A player's velocity is about to be sent; {@code shown} is what the event starts with. A
         * plugin's edit is set on the player. False when a plugin refused the send.
         */
        boolean send(ServerPlayer player, Vec3 shown);
    }

    private static volatile Prime prime;
    private static volatile Firework firework;
    private static volatile Push push;
    private static volatile Velocity velocity;

    // Server thread only: what the game's caller of the knockback about to run knows of it, bound
    // to its target and set only while a plugin listens. The knockback takes it as it starts; one
    // from anywhere else (a mod) finds none and is UNKNOWN.
    private static Entity noteTarget;
    private static Knockback.Cause noteCause;
    private static Entity noteAttacker;

    // Server thread only: the note the knockback in hand took.
    private static Knockback.Cause cause;
    private static Entity attacker;

    private BlastMixinSupport() {}

    public static synchronized void set(
            Prime newPrime, Firework newFirework, Push newPush, Velocity newVelocity) {
        prime = newPrime;
        firework = newFirework;
        push = newPush;
        velocity = newVelocity;
    }

    /** Turns off every switch {@code owner} holds. */
    public static synchronized void clear(Object owner) {
        if (prime == owner) {
            prime = null;
        }
        if (firework == owner) {
            firework = null;
        }
        if (push == owner) {
            push = null;
        }
        if (velocity == owner) {
            velocity = null;
        }
    }

    public static Prime prime() {
        return prime;
    }

    public static Firework firework() {
        return firework;
    }

    public static Push push() {
        return push;
    }

    public static Velocity velocity() {
        return velocity;
    }

    /**
     * Asks before the entity writes anything of its own explosion; nothing changed on the client or
     * off the server thread. Null when refused.
     */
    public static Blast prime(Prime handler, Entity entity, float radius, boolean fire) {
        if (FireMixinSupport.serverLevel(entity.level()) == null) {
            return Blast.UNCHANGED;
        }
        return handler.prime(entity, radius, fire);
    }

    public static boolean fireworkRefused(Firework handler, Entity rocket) {
        return FireMixinSupport.serverLevel(rocket.level()) != null && handler.refused(rocket);
    }

    /** Notes who is about to knock {@code target} back and why. */
    public static void note(LivingEntity target, Knockback.Cause why, Entity by) {
        if (push == null || FireMixinSupport.serverLevel(target.level()) == null) {
            return;
        }
        noteTarget = target;
        noteCause = why;
        noteAttacker = by;
    }

    /** A knockback of {@code target} starts: the note for it, if there is one, is its own. */
    public static void takeNote(LivingEntity target) {
        if (FireMixinSupport.serverLevel(target.level()) == null) {
            return;
        }
        cause = Knockback.Cause.UNKNOWN;
        attacker = null;
        if (noteTarget == target) {
            cause = noteCause;
            attacker = noteAttacker;
            noteTarget = null;
            noteCause = null;
            noteAttacker = null;
        }
    }

    /**
     * {@code LivingEntity#knockback} is about to write {@code x, y, z}. True to let the game write
     * it; on an edit the velocity is written here.
     */
    public static boolean knockback(
            Push handler, LivingEntity entity, double force, double x, double y, double z) {
        if (FireMixinSupport.serverLevel(entity.level()) == null) {
            return true;
        }
        // Taken at the start of this knockback; a handler's own knockback takes another.
        Knockback.Cause why = cause != null ? cause : Knockback.Cause.UNKNOWN;
        Entity by = attacker;
        cause = null;
        attacker = null;
        Vec3 old = entity.getDeltaMovement();
        Vec3 vector = new Vec3(x - old.x, y - old.y, z - old.z);
        Vec3 answer = handler.push(entity, by, by, why, force, vector);
        if (answer == vector) {
            return true;
        }
        if (answer != null) {
            entity.setDeltaMovement(old.add(answer));
        }
        return false;
    }

    /**
     * An attack is about to push {@code target} by {@code x, y, z}. True to let the game push; on
     * an edit the target is pushed here.
     */
    public static boolean attackPush(
            Push handler, Entity target, Entity attacker, double x, double y, double z) {
        // Their push is no push: Paper raises nothing for them either.
        if (target instanceof BlockAttachedEntity
                || target instanceof AbstractWindCharge
                || FireMixinSupport.serverLevel(target.level()) == null) {
            return true;
        }
        Vec3 vector = new Vec3(x, y, z);
        Vec3 answer =
                handler.push(
                        target, attacker, attacker, Knockback.Cause.PUSH, vector.length(), vector);
        if (answer == vector) {
            return true;
        }
        if (answer != null) {
            target.push(answer.x, answer.y, answer.z);
        }
        return false;
    }
}
