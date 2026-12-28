// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * What a plugin asked of a new world (ADR-068). For a folder that already holds a {@code
 * level.dat}, the stored seed, structures flag and terrain win over these.
 *
 * @param name the Bukkit world name, which is also the folder under the world container
 * @param key the dimension key, for example {@code minecraft:arena}
 * @param generatorSettings the JSON of a flat world's settings; blank for the default
 */
public record WorldRequest(
        String name,
        String key,
        WorldEnvironment environment,
        long seed,
        Terrain terrain,
        String generatorSettings,
        boolean structures,
        boolean hardcore,
        boolean keepSpawnLoaded) {

    /** Bukkit's {@code WorldType}. */
    public enum Terrain {
        NORMAL,
        FLAT,
        AMPLIFIED,
        LARGE_BIOMES
    }
}
