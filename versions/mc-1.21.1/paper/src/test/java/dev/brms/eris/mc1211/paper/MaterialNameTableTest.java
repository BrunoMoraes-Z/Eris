// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** ADR-029 Amendment A, A3: the name table. */
class MaterialNameTableTest {

    private final EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();

    private List<String> assign(Path file, Set<String> live, String... vanillaNames) {
        return MaterialNameTable.read(file, log).assign(live, Set.of(vanillaNames)).stream()
                .map(row -> row.key() + "=" + row.name())
                .toList();
    }

    @Test
    void namesAreKeptAppendedAndNeverReused(@TempDir Path server) throws IOException {
        Path file = server.resolve(".eris/material-names.tsv");
        assertThat(assign(file, Set.of("zed:b", "a:b_c")))
                .containsExactly("a:b_c=A_B_C", "zed:b=ZED_B");

        // A colliding key comes later, and a key that sorts first: both are appended.
        assertThat(assign(file, Set.of("zed:b", "a:b_c", "a_b:c", "a:a")))
                .startsWith("a:b_c=A_B_C", "zed:b=ZED_B", "a:a=A_A")
                .last()
                .asString()
                .startsWith("a_b:c=A_B_C_");

        // Removed: no constant, the row stays and the name stays taken.
        assertThat(assign(file, Set.of("a_b:c"))).singleElement().asString().contains("A_B_C_");
        assertThat(Files.readAllLines(file)).contains("a:b_c\tA_B_C", "zed:b\tZED_B");
        assertThat(MaterialNameTable.read(file, log).keyOf("ZED_B")).isEqualTo("zed:b");

        // Returned: its old place in the order.
        assertThat(assign(file, Set.of("zed:b", "a:b_c")))
                .containsExactly("a:b_c=A_B_C", "zed:b=ZED_B");
        assertThat(log.at(System.Logger.Level.ERROR)).isEmpty();
    }

    @Test
    void aNameNewerPaperTookIsRenamedInTheFile(@TempDir Path server) throws IOException {
        Path file = server.resolve("names.tsv");
        assign(file, Set.of("new:thing"));

        assertThat(assign(file, Set.of("new:thing"), "NEW_THING"))
                .singleElement()
                .asString()
                .startsWith("new:thing=NEW_THING_");
        assertThat(Files.readString(file)).startsWith("new:thing\tNEW_THING_");
        assertThat(log.at(System.Logger.Level.WARNING)).hasSize(1);
    }

    @Test
    void damagedRowsAreDroppedAndTheFileCopied(@TempDir Path server) throws IOException {
        Path file = server.resolve("names.tsv");
        String damaged =
                "mod:good\tMOD_GOOD\r\nrubbish\nmod:x\tbad name\nmod:other\tMOD_GOOD\n\u0000\n";
        Files.writeString(file, damaged);
        Files.writeString(server.resolve("names.tsv.bak"), "older");

        assertThat(assign(file, Set.of("mod:good", "mod:new")))
                .containsExactly("mod:good=MOD_GOOD", "mod:new=MOD_NEW");

        assertThat(Files.readString(server.resolve("names.tsv.bak"))).isEqualTo("older");
        assertThat(Files.readString(server.resolve("names.tsv.bak.1"))).isEqualTo(damaged);
        assertThat(Files.readString(file)).isEqualTo("mod:good\tMOD_GOOD\nmod:new\tMOD_NEW\n");
        assertThat(log.at(System.Logger.Level.ERROR)).hasSize(1);
    }

    @Test
    void aCutRowOrAnEmptyFileIsDamage(@TempDir Path server) throws IOException {
        Path file = server.resolve("names.tsv");
        String cut = "mod:whole\tMOD_WHOLE\nwaystones:yellow_sharestone\tWAYSTONES_YELLOW_SHARES";
        Files.writeString(file, cut);

        assertThat(assign(file, Set.of("mod:whole", "waystones:yellow_sharestone")))
                .containsExactly(
                        "mod:whole=MOD_WHOLE",
                        "waystones:yellow_sharestone=WAYSTONES_YELLOW_SHARESTONE");
        assertThat(Files.readString(server.resolve("names.tsv.bak"))).isEqualTo(cut);
        assertThat(log.at(System.Logger.Level.ERROR)).hasSize(1);

        // Complete rows but no final newline: kept, and reported.
        Files.writeString(file, "mod:whole\tMOD_WHOLE");
        assertThat(assign(file, Set.of())).isEmpty();
        assertThat(Files.readString(file)).isEqualTo("mod:whole\tMOD_WHOLE\n");
        assertThat(log.at(System.Logger.Level.ERROR)).hasSize(2);

        // Empty, with nothing to write: reported once, not at every start.
        Files.writeString(file, "");
        assertThat(assign(file, Set.of())).isEmpty();
        assertThat(file).doesNotExist();
        assertThat(server.resolve("names.tsv.bak.2")).exists();
        assign(file, Set.of());
        assertThat(log.at(System.Logger.Level.ERROR)).hasSize(3);
    }

    @Test
    void anUnreadableTableIsLeftAloneAndEveryKeyIsNamed(@TempDir Path server) throws IOException {
        Path file = Files.createDirectories(server.resolve("names.tsv"));
        Files.writeString(file.resolve("inside"), "x");

        assertThat(assign(file, Set.of("mod:a"))).containsExactly("mod:a=MOD_A");

        assertThat(file.resolve("inside")).hasContent("x");
        assertThat(log.at(System.Logger.Level.ERROR)).hasSize(1);
    }

    @Test
    void whenTheTableCannotBeWrittenOnlyRecordedNamesBecomeConstants(@TempDir Path server)
            throws IOException {
        Path file = server.resolve("names.tsv");
        assign(file, Set.of("mod:old"));
        // Windows refuses to replace a read-only file, POSIX to create in a read-only directory.
        file.toFile().setWritable(false);
        boolean posix = server.getFileSystem().supportedFileAttributeViews().contains("posix");
        if (posix) {
            server.toFile().setWritable(false);
            assumeTrue(!Files.isWritable(server), "running with rights that ignore the mode");
        }
        try {
            MaterialNameTable table = MaterialNameTable.read(file, log);
            assertThat(table.assign(Set.of("mod:old", "mod:new"), Set.of()))
                    .extracting(MaterialNameTable.Row::name)
                    .containsExactly("MOD_OLD");
            // Still known, so that a saved item with this name is not dropped in this run.
            assertThat(table.keyOf("MOD_NEW")).isEqualTo("mod:new");
            assertThat(log.at(System.Logger.Level.ERROR)).hasSize(1);
            assertThat(Files.readString(file)).isEqualTo("mod:old\tMOD_OLD\n");
        } finally {
            server.toFile().setWritable(true);
            file.toFile().setWritable(true);
        }
        try (var files = Files.list(server)) {
            assertThat(files).containsExactly(file);
        }
    }
}
