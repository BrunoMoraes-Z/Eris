// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import org.bukkit.Material;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-029 Amendment A, A7: with plugins and no mod entries the enum equals Paper's. */
class MaterialNoEntriesTest {

    @Test
    void theGamesOwnKeysAddNothingAndWriteNothing(@TempDir Path server) throws Exception {
        List<String> blocks;
        try (InputStream in =
                getClass().getResourceAsStream("/dev/brms/eris/mc1211/paper/block-data.tsv")) {
            blocks =
                    new String(in.readAllBytes(), StandardCharsets.UTF_8)
                            .lines()
                            .filter(line -> line.startsWith("minecraft:"))
                            .map(line -> line.split("\t")[0])
                            .toList();
        }
        assertThat(blocks).isNotEmpty();
        EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();
        ModdedMaterials.publish(
                id -> id.equals("minecraft:block") ? blocks : List.of("minecraft:stick"),
                key -> Optional.empty(),
                server,
                log);

        try (URLClassLoader originals = EnumFixtures.originals()) {
            assertThat(Material.values())
                    .extracting(Enum::name)
                    .containsExactlyElementsOf(
                            java.util.Arrays.stream(
                                            originals
                                                    .loadClass(Material.class.getName())
                                                    .getEnumConstants())
                                    .map(constant -> ((Enum<?>) constant).name())
                                    .toList());
        }
        assertThat(log.lines).isEmpty();
        assertThat(server.resolve(".eris")).doesNotExist();
    }
}
