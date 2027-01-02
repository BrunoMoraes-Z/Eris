// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What a mob has beyond a living entity (Bukkit {@code Mob} and Paper's {@code Pathfinder},
 * ADR-072). Like {@link RaiderBridge} it stands for the entity and resolves the game object on each
 * call. Reads also answer for a mob that is dead or removed while its object exists; writes, looks
 * and moves to a mob that is gone do nothing.
 */
public interface MobBridge {

    /** What the navigation of a mob may do. */
    enum PathOption {
        /** Swim up in water. */
        FLOAT,
        OPEN_DOORS,
        /** Walk through doors that are open. */
        PASS_DOORS
    }

    /** Whether its main hand is the left one (racy snapshot). */
    @AnyThread
    boolean isLeftHanded();

    @MainThread
    void setLeftHanded(boolean leftHanded);

    /** Whether it shows that it attacks (racy snapshot). */
    @AnyThread
    boolean isAggressive();

    /** Sets {@link #isAggressive()}. The mob's own goals may set it again. */
    @MainThread
    void setAggressive(boolean aggressive);

    /** Whether the mob thinks by itself (racy snapshot). True unless a plugin forbade it. */
    @AnyThread
    boolean isAware();

    /**
     * Sets {@link #isAware()}. With {@code false} its goals, senses, brain and navigation rest, but
     * it still moves and is pushed, unlike with {@link LivingEntityBridge#setAi}. Only Paper has
     * this state. It is saved with the entity under Paper's key, only when {@code false}, and acts
     * only while plugins run.
     */
    @MainThread
    void setAware(boolean aware);

    /** Turns the head to a place, at most so many degrees per tick, through the game's control. */
    @MainThread
    void lookAt(Vec3d place, float yawSpeed, float pitchSpeed);

    /** How many degrees per tick it turns its head by itself; the game asks the mob. */
    @MainThread
    int headYawSpeed();

    /** How far it can look up or down, in degrees; the game asks the mob. */
    @MainThread
    int maxHeadPitch();

    /** The experience it would leave now, by the game's own computation; mods may change it. */
    @MainThread
    int experienceReward();

    /** Whether the sun would burn it here, which the game partly leaves to chance. */
    @MainThread
    boolean isInDaylight();

    /**
     * Finds a way to a place without going there. It may take long for a far place, as in the game.
     */
    @MainThread
    Optional<MobPath> findPath(Vec3d place);

    /** As {@link #findPath(Vec3d)}, up to the distance the game keeps from an entity. */
    @MainThread
    Optional<MobPath> findPath(EntityBridge target);

    /**
     * Walks to a place through the mob's own navigation. Its goals go on and may replace the walk.
     *
     * @param speed a factor of the mob's own speed
     * @return whether it found a way and set off
     */
    @MainThread
    boolean moveTo(Vec3d place, double speed);

    /** As {@link #moveTo(Vec3d, double)}, to where the entity is now. */
    @MainThread
    boolean moveTo(EntityBridge target, double speed);

    /** The way it walks now; empty when it does not walk. */
    @MainThread
    Optional<MobPath> path();

    /** Ends the walk. */
    @MainThread
    void stopMoving();

    @MainThread
    boolean pathOption(PathOption option);

    /** Sets a {@link PathOption}; not saved by the game. */
    @MainThread
    void setPathOption(PathOption option, boolean allowed);
}
