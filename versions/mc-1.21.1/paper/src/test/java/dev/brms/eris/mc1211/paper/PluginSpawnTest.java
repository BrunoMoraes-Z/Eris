// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason;
import org.junit.jupiter.api.Test;

class PluginSpawnTest {

    @Test
    void aSpawnTheGameStartsKeepsDefaultAndPluginSpawnsNest() {
        assertThat(PluginSpawn.current()).isEqualTo(SpawnReason.DEFAULT);

        SpawnReason outer = PluginSpawn.begin(SpawnReason.CUSTOM);
        assertThat(PluginSpawn.current()).isEqualTo(SpawnReason.CUSTOM);
        SpawnReason inner = PluginSpawn.begin(SpawnReason.COMMAND);
        assertThat(PluginSpawn.current()).isEqualTo(SpawnReason.COMMAND);
        PluginSpawn.end(inner);
        assertThat(PluginSpawn.current()).isEqualTo(SpawnReason.CUSTOM);
        PluginSpawn.end(outer);

        assertThat(PluginSpawn.current()).isEqualTo(SpawnReason.DEFAULT);
    }
}
