// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.loader.NmsGrants;
import dev.brms.eris.plugin.remap.SpigotRemapStage;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A jar with classes for a Java far beyond what the bytecode reader parses (real engine). */
class SpigotRemapNewerClassTest {

    @TempDir Path root;

    @Test
    void aNewerClassIsCopiedUnchangedAndTheRestIsRemapped() throws IOException {
        byte[] newer = SpigotRemapperTest.plugin();
        newer[6] = 0;
        newer[7] = (byte) 250;
        Path jar = root.resolve("p.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            entry(zip, "plugin.yml", "name: P\n".getBytes(StandardCharsets.UTF_8));
            entry(zip, "com/x/Plugin.class", SpigotRemapperTest.plugin());
            entry(zip, "com/x/v99/Adapter.class", newer);
        }
        // The mapping text is not read: the engine gets the parsed fixture mappings below.
        Path tiny = root.resolve("reobf.tiny");
        Files.writeString(tiny, "tiny\t2\t0\tmojang+yarn\tspigot\n");
        var mappings = SpigotRemapperTest.mappings();
        SpigotRemapStage stage =
                new SpigotRemapStage(
                        true,
                        NmsGrants.parse(List.of("P")),
                        () -> Optional.of(tiny),
                        SpigotRemapperTest.GAME,
                        (ignored, game, classes) ->
                                new SpigotRemapper().remap(mappings, game, classes),
                        root.resolve("cache"),
                        System.getLogger("test"));

        Path remapped = stage.prepare("P", jar);

        assertThat(remapped).isNotEqualTo(jar);
        try (ZipFile zip = new ZipFile(remapped.toFile())) {
            assertThat(zip.getInputStream(zip.getEntry("com/x/v99/Adapter.class")).readAllBytes())
                    .isEqualTo(newer);
            assertThat(zip.getInputStream(zip.getEntry("com/x/Plugin.class")).readAllBytes())
                    .isNotEqualTo(SpigotRemapperTest.plugin());
        }
    }

    private static void entry(ZipOutputStream zip, String name, byte[] bytes) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        zip.write(bytes);
        zip.closeEntry();
    }
}
