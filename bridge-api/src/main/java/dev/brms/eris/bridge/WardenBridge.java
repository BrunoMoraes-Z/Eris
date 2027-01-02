// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What a warden has beyond a monster (Bukkit {@code Warden},
 * ADR-072 Amendment A), a mod's subclass included. Like {@link RaiderBridge} it stands for the
 * entity. A read answers from the game object, also when the entity is dead or removed, and never
 * with a made-up value; a write to one that is gone does nothing.
 * Main thread for the anger, which the game keeps in plain maps.
 */
public interface WardenBridge {

    /** The anger at its worst suspect, 0 to 150; from 40 it is agitated, from 80 angry. */
    @MainThread
    int highestAnger();

    /** The anger at one entity. */
    @MainThread
    int anger(EntityBridge entity);

    /** Sets {@link #anger}, limited to 0 to 150; 0 makes it forget the entity. */
    @MainThread
    void changeAnger(EntityBridge entity, int anger);

    /** The entity it is angry at, only from 80 on. */
    @MainThread
    Optional<EntityBridge> angryAt();

    /** Makes it look into a noise at a place. */
    @MainThread
    void disturb(Vec3d place);
}
