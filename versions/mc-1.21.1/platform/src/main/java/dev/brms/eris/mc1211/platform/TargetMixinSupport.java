// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.EntityTarget;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.Brain;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.event.entity.living.LivingChangeTargetEvent;

/**
 * Entry of the mob target Mixins into the bridge (ADR-052). The handler field is volatile and null
 * unless a plugin listens. The note (why the game is about to set a target) is one record of static
 * fields, written only while the handler is set, matched by identity and cleared by the next
 * decision. The mob the bridge is writing is kept whether or not anyone listens.
 */
public final class TargetMixinSupport {

    /** Implemented by the bridge. No method throws. */
    public interface Handler {
        /** Every mod had its say on {@code event}; the answer of the plugins is written into it. */
        void decide(LivingChangeTargetEvent event);

        /** A tempt goal found {@code player}. Returns the player to follow, or null. */
        Player tempted(Mob mob, Player player);

        /** A tempting sensor is about to remember {@code player}. False: skip that write. */
        boolean remembers(Mob mob, Brain<?> brain, Player player);
    }

    private static volatile Handler handler;
    // Server thread only.
    private static Mob noteMob;
    private static LivingEntity noteTarget;
    private static EntityTarget.Reason noteReason;
    private static Mob written;

    private TargetMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    /** Null turns the hook off. Any thread. */
    public static void set(Handler next) {
        handler = next;
    }

    /** {@code mob} is about to be given {@code target} for {@code reason}. */
    public static void note(Mob mob, LivingEntity target, EntityTarget.Reason reason) {
        if (handler != null && !mob.level().isClientSide) {
            noteMob = mob;
            noteTarget = target;
            noteReason = reason;
        }
    }

    /** {@link #note} for the sites that tell a player from anything else. */
    public static void noteClosest(Mob mob, LivingEntity target) {
        if (handler != null) {
            note(mob, target, closest(target));
        }
    }

    public static EntityTarget.Reason closest(LivingEntity target) {
        return target instanceof ServerPlayer
                ? EntityTarget.Reason.CLOSEST_PLAYER
                : EntityTarget.Reason.CLOSEST_ENTITY;
    }

    /** The reason noted for this mob and target, or null; forgets the note. Server thread. */
    public static EntityTarget.Reason takeNote(LivingEntity mob, LivingEntity target) {
        EntityTarget.Reason reason = noteMob == mob && noteTarget == target ? noteReason : null;
        clearNotes();
        return reason;
    }

    /** Forgets the note. Server thread. */
    public static void clearNotes() {
        noteMob = null;
        noteTarget = null;
        noteReason = null;
    }

    /**
     * The bridge writes the target of {@code mob}: no event. Returns what {@link #endWrite} takes.
     */
    public static Mob beginWrite(Mob mob) {
        Mob previous = written;
        written = mob;
        return previous;
    }

    public static void endWrite(Mob previous) {
        written = previous;
    }

    public static boolean writing(Mob mob) {
        return written == mob;
    }
}
