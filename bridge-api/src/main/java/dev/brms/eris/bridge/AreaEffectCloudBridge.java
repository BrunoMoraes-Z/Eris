// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;
import java.util.UUID;

/**
 * What an area effect cloud has beyond an entity (Bukkit {@code AreaEffectCloud}, ADR-065). Like
 * {@link BoatBridge} it stands for the entity and resolves the live one on each call; during {@link
 * LingeringSplash} that is the cloud not added yet. Once the cloud is gone a read answers 0, empty
 * or {@link CloudPotion#EMPTY} and a write does nothing. Durations are in ticks.
 *
 * <p>The particle is not here yet: the binding has no particle data to carry it.
 */
public interface AreaEffectCloudBridge {

    /** The radius in blocks. */
    @AnyThread
    float radius();

    /** The game limits the value to 0 to 32. */
    @MainThread
    void setRadius(float blocks);

    /** What the radius changes by when the cloud acts on an entity, usually negative. */
    @AnyThread
    float radiusOnUse();

    @MainThread
    void setRadiusOnUse(float blocks);

    /** What the radius changes by in each tick, usually negative. */
    @AnyThread
    float radiusPerTick();

    @MainThread
    void setRadiusPerTick(float blocks);

    /** How long the cloud lives after {@link #waitTime()}. */
    @AnyThread
    int duration();

    @MainThread
    void setDuration(int ticks);

    /** What the duration changes by when the cloud acts on an entity. */
    @AnyThread
    int durationOnUse();

    @MainThread
    void setDurationOnUse(int ticks);

    /** How long the cloud waits before it acts. */
    @AnyThread
    int waitTime();

    @MainThread
    void setWaitTime(int ticks);

    /** How long an entity is left alone after the cloud acted on it. */
    @AnyThread
    int reapplicationDelay();

    @MainThread
    void setReapplicationDelay(int ticks);

    @AnyThread
    CloudPotion potion();

    /**
     * Replaces the base potion, the colour and the custom effects.
     *
     * @throws IllegalArgumentException when the game has no such potion or effect; nothing changes
     */
    @MainThread
    void setPotion(CloudPotion potion);

    /** The entity responsible for the cloud, also one that is not loaded. */
    @AnyThread
    Optional<UUID> sourceUuid();

    /** Sets the responsible entity; {@code null} clears it. */
    @MainThread
    void setSource(UUID source);
}
