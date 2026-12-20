// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.util.List;
import java.util.Set;

/**
 * The classes of the jar being remapped, as written in it (Spigot names). A plugin class may extend
 * a game class and override or shadow its members, so the resolution of an inherited member has to
 * start from the plugin's own declarations.
 */
@FunctionalInterface
public interface LocalClasses {

    /** The jar has no classes. */
    LocalClasses NONE = name -> null;

    /**
     * @param supertypes super class first, then the interfaces, in the names the jar uses
     * @param fields the declared fields as {@code name:descriptor}
     */
    record Shape(List<String> supertypes, Set<String> fields) {}

    /** The shape of a class of the jar, or null when {@code internalName} is not in the jar. */
    Shape lookup(String internalName);
}
