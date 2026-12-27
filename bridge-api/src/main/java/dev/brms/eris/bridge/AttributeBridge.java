// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * One attribute of one living entity (ADR-066), from {@link LivingEntityBridge#attribute}. It
 * resolves the live entity on each call, so it may be kept and follows the entity through a
 * dimension change or a respawn. Once the entity is gone reads answer the attribute's default,
 * without modifiers, and writes do nothing.
 *
 * <p>The game creates the entity's own instance of an attribute on first use, by writing to a plain
 * map ({@code AttributeMap#getInstance}). The {@link AnyThread} reads must not do that; the {@link
 * MainThread} methods may.
 */
public interface AttributeBridge {

    /** The attribute's registry key, a mod's included. */
    @AnyThread
    String key();

    /** The value before modifiers (racy snapshot). */
    @AnyThread
    double baseValue();

    /** Sets the value before modifiers. The game limits the result, not this number. */
    @MainThread
    void setBaseValue(double value);

    /** The value with every modifier, within the attribute's range (racy snapshot). */
    @AnyThread
    double value();

    /** The default of the attribute itself, not of the entity type: 20 for the maximum health. */
    @AnyThread
    double defaultValue();

    /**
     * The modifiers active now, those of worn items and of mods included, in no order. Main thread
     * only: they are in maps the game changes while entities tick.
     */
    @MainThread
    List<AttributeModifierInfo> modifiers();

    /**
     * Adds a modifier.
     *
     * @param persistent save it with the entity; otherwise it is lost when the entity unloads
     * @throws IllegalArgumentException when the attribute already has a modifier with this key, as
     *     on Paper, or the key is no resource location; nothing changes then
     */
    @MainThread
    void addModifier(AttributeModifierInfo modifier, boolean persistent);

    /** Removes the modifier with the key; {@code false} when there is none. */
    @MainThread
    boolean removeModifier(String modifierKey);
}
