// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** The on/off states of an entity that the game saves with it (ADR-066). */
public enum EntityFlag {
    /**
     * Written: the entity's own glowing tag. Read: whether it glows now, by the tag or by the
     * effect.
     */
    GLOWING,
    /**
     * Written: the entity's own flag. Read on the server thread: whether generic damage would be
     * refused, as on Paper, which asks mods too. Read elsewhere: the flag alone, because the
     * question posts an event of NeoForge.
     */
    INVULNERABLE,
    SILENT,
    /** Whether gravity pulls the entity; the game stores the opposite. */
    GRAVITY,
    /** Whether the custom name shows without looking at the entity. */
    NAME_VISIBLE
}
