// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What a raider has beyond a monster (Bukkit {@code Raider}, ADR-070 Amendment A), a mod's subclass
 * of the game's raider included. It stands for the entity, not for one game object: every call
 * resolves the live raider as {@link EntityBridge} does. Once the raider is gone a read answers
 * {@code false}, 0 or empty and a write does nothing.
 *
 * <p>As on Paper each write changes that one value through the game's own setter and leaves the
 * raid's list of raiders as it is.
 */
public interface RaiderBridge {

    /**
     * The raid this raider belongs to ({@code Raider#getCurrentRaid}), empty when it is in none. A
     * raid that is over stays the answer until the game takes the raider out of it.
     */
    @MainThread
    Optional<RaidBridge> raid();

    /**
     * Sets {@link #raid()} and nothing else: the raider does not join a wave of the new raid, and
     * the old raid still counts it until it dies or strays from the raid. Two things follow later,
     * by the game's own rules: the raid is saved with the raider, which joins the wave {@link
     * #wave()} when it is loaded again; and a raider without a raid that {@link #canJoinRaid()} and
     * stands in one joins it within a second.
     *
     * @param raid a raid the platform handed out, or {@code null} for none
     * @throws IllegalArgumentException when the raid is not one of the platform's; nothing changes
     */
    @MainThread
    void setRaid(RaidBridge raid);

    /** The number of the wave the raider belongs to (racy snapshot). */
    @AnyThread
    int wave();

    /**
     * Sets {@link #wave()} as given. The raid keeps the raider in its old wave and no longer finds
     * it there when it dies, so a raid that holds the raider may not end before its time limit.
     */
    @MainThread
    void setWave(int wave);

    /** The block the raider's patrol walks to, in the raider's world (racy snapshot). */
    @AnyThread
    Optional<BlockCoord> patrolTarget();

    /**
     * Sets {@link #patrolTarget()} and marks the raider as patrolling, also when the target is
     * taken away.
     *
     * @param target a block of the raider's world, or {@code null} for none
     */
    @MainThread
    void setPatrolTarget(BlockCoord target);

    /** Whether the raider leads a patrol or a wave (racy snapshot). */
    @AnyThread
    boolean isPatrolLeader();

    /**
     * Sets {@link #isPatrolLeader()} and marks the raider as patrolling, also with {@code false}.
     * It neither gives nor takes the banner, and the raid keeps its leader.
     */
    @MainThread
    void setPatrolLeader(boolean leader);

    /** Whether the raider may join a raid it stands in (racy snapshot). */
    @AnyThread
    boolean canJoinRaid();

    /** Sets {@link #canJoinRaid()}. */
    @MainThread
    void setCanJoinRaid(boolean join);

    /** How long the raider has been outside its raid, in the game's own count (racy snapshot). */
    @AnyThread
    int ticksOutsideRaid();

    /** Sets {@link #ticksOutsideRaid()} as given; the game takes a raider out above its limit. */
    @MainThread
    void setTicksOutsideRaid(int ticks);

    /** Whether the raider celebrates a won raid (racy snapshot). */
    @AnyThread
    boolean isCelebrating();

    /** Sets {@link #isCelebrating()}; clients see it. */
    @MainThread
    void setCelebrating(boolean celebrating);

    /**
     * The key of the sound the raider celebrates with, for example {@code
     * minecraft:entity.pillager.celebrate}. A mod's raider may name a mod's sound. Empty when the
     * raider is gone or its class names no sound.
     */
    @AnyThread
    Optional<String> celebrationSoundKey();
}
