// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The kind of a world, mirroring {@code org.bukkit.World.Environment}. Verified against the Paper
 * 1.21.1 API jar: {@code NORMAL}, {@code NETHER}, {@code THE_END}, {@code CUSTOM}.
 *
 * <p>The platform derives it from the dimension type's {@code effects} key (overworld, the_nether,
 * the_end); an unknown effects key is {@link #CUSTOM}. See ADR-009 follow-ups for the open question
 * of whether mod dimensions that reuse overworld effects should read as {@link #NORMAL}.
 */
public enum WorldEnvironment {
    NORMAL,
    NETHER,
    THE_END,
    CUSTOM
}
