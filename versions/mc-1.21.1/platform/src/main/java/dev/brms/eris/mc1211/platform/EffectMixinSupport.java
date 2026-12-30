// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.PotionEffectChange.Cause;
import java.util.List;
import net.minecraft.world.effect.MobEffectInstance;
import net.minecraft.world.entity.AreaEffectCloud;
import net.minecraft.world.entity.LivingEntity;

/**
 * Entry of the potion effect and cloud Mixins into the bridge (ADR-071 track B2). One volatile
 * handler, null unless a plugin listens. Causes follow rule 4 of ADR-071: the caller notes the
 * cause only while a plugin listens, the question takes it, and an unnoted change (a mod's) is
 * {@code UNKNOWN}. The notes are server thread only.
 */
public final class EffectMixinSupport {

    /** What {@link Handler#add} decided. */
    public enum Verdict {
        /** A plugin cancelled: nothing changes. */
        REFUSED,
        /** The game decides as without Eris. */
        UNCHANGED,
        /** A plugin turned the override on: the old effect takes the new one. */
        OVERRIDE,
        /** A plugin turned the override off: the old effect stays. */
        KEEP
    }

    /** What the Mixins call; implemented by the bridge's combat hooks. None of them throws. */
    public interface Handler {
        /** Whether the caller runs on the server thread. */
        boolean onServerThread();

        /**
         * An effect is about to be added to, or merged into, {@code entity}.
         *
         * @param current the effect of the same type the entity has, or null
         */
        Verdict add(LivingEntity entity, MobEffectInstance current, MobEffectInstance next);

        /** Whether {@code effect} may be removed. */
        boolean remove(LivingEntity entity, MobEffectInstance effect, Cause cause, boolean cleared);

        /** The victims a cloud is about to act on, edited by plugins. */
        List<LivingEntity> cloud(AreaEffectCloud cloud, List<LivingEntity> targets);

        /** Whether a plugin listens to the clouds; the victims are computed only then. */
        boolean hearsClouds();
    }

    private static final Cause[] CAUSES = Cause.values();
    private static final int STICKY = 1 << 8;

    private static volatile Handler handler;

    // Server thread. The noted cause, ordinal + 1, with STICKY for a note that several questions
    // share; zero is no note.
    private static int note;
    private static boolean silent;

    private EffectMixinSupport() {}

    public static Handler handler() {
        return handler;
    }

    public static void set(Handler next) {
        handler = next;
    }

    /** Switches off what {@code held} still holds; a newer handler stays. */
    public static void clear(Handler held) {
        if (handler == held) {
            handler = null;
        }
    }

    /** Whether a cause note is to be taken: a plugin listens and this is the server thread. */
    public static boolean noting() {
        Handler current = handler;
        return current != null && current.onServerThread();
    }

    /** Notes {@code cause} for the next question; returns what {@link #end} restores. */
    public static int begin(Cause cause) {
        int previous = note;
        note = cause.ordinal() + 1;
        return previous;
    }

    /** As {@link #begin}, for a call that changes several entities or effects. */
    public static int beginForAll(Cause cause) {
        int previous = note;
        note = (cause.ordinal() + 1) | STICKY;
        return previous;
    }

    /** Drops the note while plugin code runs, so a change it makes is not the game's. */
    public static int suspend() {
        int previous = note;
        note = 0;
        return previous;
    }

    public static void end(int previous) {
        note = previous;
    }

    /** The cause of the question being asked now; a single note is used up. */
    public static Cause take() {
        int current = note;
        if ((current & STICKY) == 0) {
            note = 0;
        }
        return current == 0 ? Cause.UNKNOWN : CAUSES[(current & ~STICKY) - 1];
    }

    /** The game copies effects onto a new player object: nothing changes for plugins. */
    public static boolean silent() {
        return silent;
    }

    public static void silent(boolean value) {
        silent = value;
    }
}
