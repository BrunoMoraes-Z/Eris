// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.bukkit.block.Biome;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

/** ADR-057 failure policy: an enum initialised before the lists stays vanilla, and says so. */
class ModdedEnumsEarlyTest {

    @Test
    void anEnumInitialisedTooEarlyStaysVanillaWithItsOwnMessage() {
        assertThat(EntityType.values()).hasSize(131);
        EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();

        ModdedEnums.publish(
                id -> List.of("minecraft:zombie", "somemod:thing"),
                id -> java.util.Optional.empty(),
                log);
        ModdedEnums.publish(
                id -> List.of("minecraft:zombie", "somemod:thing"),
                id -> java.util.Optional.empty(),
                log);

        assertThat(EntityType.values()).hasSize(131);
        // Biome was not touched yet: it gets its constant.
        assertThat(Biome.valueOf("SOMEMOD_THING")).isNotNull();
        assertThat(log.at(System.Logger.Level.ERROR))
                .singleElement()
                .asString()
                .contains("org.bukkit.entity.EntityType was initialised before");
    }
}
