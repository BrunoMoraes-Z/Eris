// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.bridge.LightningStrike;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;

/**
 * Notes where a lightning bolt comes from (ADR-050). The strike itself is decided by the {@code
 * EntityJoinLevelEvent} listener; the cause Mixins only note, just before the game adds the bolt,
 * what that listener cannot know. A note is written only while a plugin listens ({@link #active()}
 * is one volatile read), is main thread only, and is cleared by the next decision whatever it is.
 *
 * <p>Two forms. A note on a bolt is matched by identity. The enchantment effect creates and adds
 * its bolt inside one game call, so there the note is a scope around that call, matched by level
 * and closed when the call returns.
 */
public final class LightningMixinSupport {

    /**
     * What was noted for one bolt.
     *
     * @param owner the player the game will credit after the bolt is added, or null
     */
    public record Source(LightningStrike.Cause cause, ServerPlayer owner) {}

    private static final Source UNKNOWN = new Source(LightningStrike.Cause.UNKNOWN, null);

    private static volatile boolean active;
    // Server thread only.
    private static Entity noted;
    private static LightningStrike.Cause notedCause;
    private static ServerLevel summonLevel;
    private static Source summon;

    private LightningMixinSupport() {}

    public static boolean active() {
        return active;
    }

    /** Turns the notes on or off, from any thread; it does not touch the server thread's notes. */
    public static void setActive(boolean on) {
        active = on;
    }

    /** {@code entity} is about to be added; nothing happens unless it is a bolt. */
    public static void note(Entity entity, LightningStrike.Cause cause) {
        if (active && entity instanceof LightningBolt && onServerThread(entity)) {
            noted = entity;
            notedCause = cause;
        }
    }

    /** A game call that creates and adds its own bolt starts. */
    public static void beginSummon(
            ServerLevel level, LightningStrike.Cause cause, ServerPlayer owner) {
        if (active && level.getServer().isSameThread()) {
            summonLevel = level;
            summon = new Source(cause, owner);
        }
    }

    /**
     * The call of {@link #beginSummon} returned, with or without a bolt. Closes a scope also when
     * the notes were switched off in between.
     */
    public static void endSummon() {
        ServerLevel level = summonLevel;
        if (level != null && level.getServer().isSameThread()) {
            summonLevel = null;
            summon = null;
        }
    }

    /** What was noted for {@code bolt}; forgets every note. Server thread. */
    public static Source take(LightningBolt bolt) {
        Source source = UNKNOWN;
        if (noted == bolt) {
            source = new Source(notedCause, null);
        } else if (summon != null && summonLevel == bolt.level()) {
            source = summon;
        }
        clear();
        return source;
    }

    /** Forgets every note. Server thread. */
    public static void clear() {
        noted = null;
        notedCause = null;
        summonLevel = null;
        summon = null;
    }

    private static boolean onServerThread(Entity entity) {
        return entity.level() instanceof ServerLevel level && level.getServer().isSameThread();
    }
}
