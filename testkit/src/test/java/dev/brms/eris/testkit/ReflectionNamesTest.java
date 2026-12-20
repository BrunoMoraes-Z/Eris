// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The generator of the reflection fixture's names, over a small synthetic tiny file. */
class ReflectionNamesTest {

    private static final String TINY =
            "tiny\t2\t0\tmojang+yarn\tspigot\n"
                    + "c\tn/Level\tn/World\n"
                    + "\tf\tLn/RandomSource;\trandom\tz\n"
                    + "\tm\t()J\tgetGameTime\tZ\n"
                    + "\tm\t(Ln/BlockPos;)Ln/BlockState;\tgetBlockState\ta_\n"
                    + "c\tn/ServerLevel\tn/WorldServer\n"
                    + "\tf\tI\temptyTime\tQ\n"
                    + "\tm\t()J\tgetSeed\tC\n"
                    + "c\tn/BlockPos\tn/BlockPosition\n"
                    + "c\torg/bukkit/craftbukkit/CraftServer\torg/bukkit/craftbukkit/v1_21_R1/CraftServer\n";

    @Test
    void readsClassAndMemberNamesFromTheSpigotColumn() throws Exception {
        ReflectionNames names = ReflectionNames.parse(TINY);

        assertThat(names.spigotClass("n/Level")).isEqualTo("n.World");
        assertThat(names.spigotField("n/ServerLevel", "emptyTime", "I")).isEqualTo("Q");
        assertThat(names.spigotMethod("n/Level", "getGameTime", "()J")).isEqualTo("Z");
        assertThat(names.spigotMethod("n/Level", "getBlockState", "(Ln/BlockPos;)Ln/BlockState;"))
                .isEqualTo("a_");
        assertThatThrownBy(() -> names.spigotMethod("n/Level", "getGameTime", "()I"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAFileThatIsNotTinyV2() {
        assertThatThrownBy(() -> ReflectionNames.parse("v1\tfoo\n"))
                .isInstanceOf(java.io.IOException.class);
    }

    @Test
    void addsTheGeneratedResourceToACopyOfTheFixtureJar(@TempDir Path directory) throws Exception {
        Path jar = directory.resolve("fixture.jar");
        try (ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(jar))) {
            out.putNextEntry(new ZipEntry("plugin.yml"));
            out.write("name: X\n".getBytes());
            out.closeEntry();
        }
        Properties properties = new Properties();
        properties.setProperty("class.level", "n.World");

        Path copy =
                ReflectionNames.withNames(
                        jar, directory.resolve("out").resolve("copy.jar"), properties);

        try (ZipFile zip = new ZipFile(copy.toFile())) {
            assertThat(
                            new String(
                                    zip.getInputStream(zip.getEntry("names.properties"))
                                            .readAllBytes()))
                    .isEqualTo("class.level=n.World\n");
            assertThat(zip.getEntry("plugin.yml")).isNotNull();
        }
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            assertThat(zip.getEntry("names.properties")).as("the original is untouched").isNull();
        }
    }
}
