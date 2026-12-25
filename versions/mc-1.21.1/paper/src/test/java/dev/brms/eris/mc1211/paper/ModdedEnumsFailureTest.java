// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.bukkit.block.Biome;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

/** ADR-057 failure policy: a list that cannot be read leaves that one enum vanilla. */
class ModdedEnumsFailureTest {

    @Test
    void aFailingListLeavesItsEnumVanillaAndLogsOnce() {
        EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();
        ModdedEnums.publish(
                id -> {
                    if (id.equals("minecraft:entity_type")) {
                        throw new IllegalStateException("no registry");
                    }
                    return List.of("somemod:forest");
                },
                id -> java.util.Optional.empty(),
                log);

        assertThat(EntityType.values()).hasSize(131);
        assertThat(ErisEntity.typeOf("somemod:boar")).isSameAs(EntityType.UNKNOWN);
        assertThat(Biome.valueOf("SOMEMOD_FOREST").getKey()).hasToString("somemod:forest");
        assertThat(log.at(System.Logger.Level.ERROR))
                .singleElement()
                .asString()
                .contains("cannot read the minecraft:entity_type registry");
    }
}
