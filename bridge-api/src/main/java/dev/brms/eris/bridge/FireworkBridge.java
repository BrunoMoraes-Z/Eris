// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What a firework rocket has beyond a projectile (Bukkit {@code Firework}, ADR-072 Amendment A), a
 * mod's subclass included. Like {@link RaiderBridge} it stands for the entity. A read answers from
 * the game object, also when the entity is dead or removed, and never with a made-up value; a write
 * to one that is gone does nothing.
 */
public interface FireworkBridge {

    /** The rocket as an item; its effects are in its components. */
    @MainThread
    ItemSnapshot item();

    /** Sets {@link #item()} alone: the time until it bursts stays. Empty is a plain rocket. */
    @MainThread
    void setItem(ItemSnapshot item);

    /** The ticks it has flown (racy snapshot). */
    @AnyThread
    int flown();

    @MainThread
    void setFlown(int ticks);

    /** The ticks of flight after which it bursts (racy snapshot). */
    @AnyThread
    int lifetime();

    @MainThread
    void setLifetime(int ticks);

    /** The gliding entity it pushes. */
    @MainThread
    Optional<EntityBridge> attachedTo();

    /** Sets {@link #attachedTo()}; {@code null} lets it fly alone. */
    @MainThread
    void setAttachedTo(EntityBridge entity);

    /** Whether it flies where it was shot and not upwards (racy snapshot). */
    @AnyThread
    boolean shotAtAngle();

    @MainThread
    void setShotAtAngle(boolean angled);
}
