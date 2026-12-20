// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

/**
 * The port through which the Paper binding reads the bytes of game classes (ADR-017 Amendment B).
 * The plugin layer does not delegate resources, so the binding cannot read them with its own class
 * loader; an implementation that sees the game layer does. No type of the game or of a bytecode
 * library appears here. The caller reads what it needs from the bytes and discards them: nothing is
 * cached on disk.
 */
@FunctionalInterface
public interface GameClassBytes {

    /** A source that has no class. */
    GameClassBytes NONE = name -> null;

    /**
     * @param internalName a class in the game's own (Mojang) mapping, for example {@code
     *     net/minecraft/world/level/Level}
     * @return the class file, or null when the game has no such class or it cannot be read
     */
    byte[] read(String internalName);
}
