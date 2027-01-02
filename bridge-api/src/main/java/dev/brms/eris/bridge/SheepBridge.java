// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * What a sheep has beyond an animal (Bukkit {@code Sheep}, ADR-071 "Mob data"), a mod's subclass
 * included. Like {@link RaiderBridge} it stands for the entity. A read also answers for a sheep
 * that is dead or removed while its game object exists; after that it is empty or {@code false}. A
 * write to a sheep that is gone does nothing. No write fires {@link AnimalHooks#dye()}, {@link
 * AnimalHooks#regrow()} or {@link EntityHooks#shear()}, and none drops wool.
 */
public interface SheepBridge {

    /**
     * The serialized name of the game's {@code DyeColor}, such as {@code light_blue}, also of a
     * shorn sheep (racy snapshot). Empty only when the game object is gone.
     */
    @AnyThread
    Optional<String> color();

    /** Sets {@link #color()}; a name the game does not know is ignored. */
    @MainThread
    void setColor(String color);

    /** Whether the sheep has no fleece (racy snapshot). */
    @AnyThread
    boolean sheared();

    @MainThread
    void setSheared(boolean sheared);
}
