// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.world.entity.MobSpawnType;

/**
 * The spawn type a mob got from {@code finalizeSpawn} in this life. NeoForge also saves it and
 * reads it back, so {@code Mob#getSpawnType} of a bee leaving its hive still says how the bee was
 * first made; the spawn hook must not.
 */
public interface SpawnTypeCarrier {
    MobSpawnType eris$spawnedNow();

    /** The reason of a child the game adds without {@code finalizeSpawn} (ADR-071 track E1). */
    void eris$spawnedAs(MobSpawnType type);
}
