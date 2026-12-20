// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import java.util.Map;

/**
 * The bytecode side of the remap stage: renames every Minecraft and CraftBukkit reference of a set
 * of class files. It is a port because it needs ASM, which lives in the plugin layer (ADR-024), not
 * in the game layer that holds this module; the Paper binding implements it.
 */
public interface ClassSetRemapper {

    /**
     * @param mappings the Spigot to Mojang names
     * @param game the game's class hierarchy in Mojang names
     * @param classes every class file of the jar by entry name (including {@code
     *     META-INF/versions/N/} copies), in jar order
     * @return the remapped class files by their new entry names, in the same order. A class whose
     *     own name is mapped gets a new entry name
     * @throws RuntimeException when a class cannot be remapped; the stage fails that plugin only
     */
    Map<String, byte[]> remap(
            SpigotMappings mappings, ClassHierarchy game, Map<String, byte[]> classes);
}
