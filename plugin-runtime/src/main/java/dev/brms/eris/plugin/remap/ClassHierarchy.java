// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.util.List;

/**
 * The game's class hierarchy, the port of ADR-017. Names are internal names ({@code
 * net/minecraft/world/level/Level}) in the game's own (Mojang) mapping, so this module never sees a
 * Minecraft class: the Paper binding implements it by reading class bytes.
 */
@FunctionalInterface
public interface ClassHierarchy {

    /** A hierarchy that knows no class. */
    ClassHierarchy NONE = name -> null;

    /**
     * @param internalName a class of the game
     * @return the super class first, then the directly implemented interfaces; null when the class
     *     is not a game class. An empty list means a root class
     */
    List<String> supertypes(String internalName);

    /** Drops whatever the hierarchy cached; called when the stage is done. */
    default void release() {}
}
