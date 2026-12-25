// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import org.bukkit.block.Biome;
import org.bukkit.entity.EntityType;
import org.junit.jupiter.api.Test;

/** ADR-057: with plugins and no mod entries the enums equal Paper's. */
class ModdedEnumsNoEntriesTest {

    @Test
    void theGamesOwnKeysAddNothing() throws Exception {
        // The vanilla entity types as the game reports them (ADR-025's table).
        List<String> entities =
                Files.readAllLines(Path.of(System.getProperty("eris.entityTraits"))).stream()
                        .filter(line -> !line.isBlank())
                        .map(line -> line.split("\t")[0])
                        .toList();
        try (URLClassLoader originals = EnumFixtures.originals()) {
            Class<?> biome = originals.loadClass(Biome.class.getName());
            List<String> biomes = new ArrayList<>();
            for (Object constant : biome.getEnumConstants()) {
                biomes.add(String.valueOf(biome.getMethod("getKey").invoke(constant)));
            }
            EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();
            ModdedEnums.publish(
                    id -> id.equals("minecraft:entity_type") ? entities : biomes,
                    id -> java.util.Optional.empty(),
                    log);

            for (Class<?> type : List.of(EntityType.class, Biome.class)) {
                assertThat(EnumFixtures.constants(type))
                        .isEqualTo(EnumFixtures.constants(originals.loadClass(type.getName())));
            }
            assertThat(log.lines).isEmpty();
        }
    }
}
