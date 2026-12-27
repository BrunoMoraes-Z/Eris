// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A lingering potion broke and is about to leave its cloud (ADR-065; Bukkit {@code
 * LingeringPotionSplashEvent}). {@link ProjectileHit} fired before. The cloud is complete but not
 * in the world yet, and a handler may change it through {@link EntityBridge#areaEffectCloud()}. A
 * cancel leaves no cloud and shows no particles; the potion is gone in any case.
 *
 * <p>Fired for a potion without effects too, so that a plugin can give the cloud some. A cloud that
 * still has none is not added, unless {@link #allowEmptyCloud()}.
 *
 * <p>Not {@link Vetoable}: there is no NeoForge event. Main-thread confined: a handler must not
 * retain the instance.
 */
public final class LingeringSplash {

    private final EntityBridge potion;
    private final ProjectileImpact impact;
    private final EntityBridge cloud;
    private boolean allowEmptyCloud;
    private boolean cancelled;

    /**
     * @param cloud usable while the event runs although it is not in the world
     */
    public LingeringSplash(EntityBridge potion, ProjectileImpact impact, EntityBridge cloud) {
        this.potion = Objects.requireNonNull(potion, "potion");
        this.impact = Objects.requireNonNull(impact, "impact");
        this.cloud = Objects.requireNonNull(cloud, "cloud");
    }

    /** The potion; {@link ItemBridge#thrownItem} answers its item. */
    public EntityBridge potion() {
        return potion;
    }

    public ProjectileImpact impact() {
        return impact;
    }

    public EntityBridge cloud() {
        return cloud;
    }

    /** Whether a cloud without effects is added; false unless a handler asks for it. */
    public boolean allowEmptyCloud() {
        return allowEmptyCloud;
    }

    public void allowEmptyCloud(boolean allow) {
        this.allowEmptyCloud = allow;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
