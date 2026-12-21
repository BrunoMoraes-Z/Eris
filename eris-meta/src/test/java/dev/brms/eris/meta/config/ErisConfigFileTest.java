// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.meta.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.meta.config.ErisConfigFile.Edit;
import dev.brms.eris.meta.config.ErisConfigFile.TypeMismatch;
import dev.brms.eris.meta.config.ErisConfigFile.Value;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ErisConfigFileTest {

    @TempDir Path dir;

    // ---- Reading -------------------------------------------------------------------------

    @Test
    void anEmptyFileHasNoKeysAndNoProblems() {
        ErisConfigFile config = ErisConfigFile.parse("");

        assertThat(config.entries()).isEmpty();
        assertThat(config.problems()).isEmpty();
        assertThat(config.getBoolean("spark", "enabled")).isEmpty();
        assertThat(config.getBoolean("spark", "enabled", true)).isTrue();
    }

    @Test
    void readsTablesKeysAndSkipsCommentsAndBlankLines() {
        ErisConfigFile config =
                ErisConfigFile.parse(
                        "# header\n\n[spark] # why\n# about enabled\nenabled = false # off\n"
                                + "[plugins.veto]\nblocks=true\n");

        assertThat(config.getBoolean("spark", "enabled")).contains(false);
        assertThat(config.getBoolean("plugins.veto", "blocks")).contains(true);
        assertThat(config.entries())
                .extracting(e -> e.table() + "." + e.key() + "@" + e.line())
                .containsExactly("spark.enabled@5", "plugins.veto.blocks@7");
        assertThat(config.tableLines()).containsEntry("spark", 3).containsEntry("plugins.veto", 6);
    }

    @Test
    void aKeyBelongsOnlyToTheTableItIsIn() {
        ErisConfigFile config = ErisConfigFile.parse("[other]\nenabled = false\n");

        assertThat(config.contains("spark", "enabled")).isFalse();
        assertThat(config.getBoolean("spark", "enabled", true)).isTrue();
    }

    @Test
    void rootKeysBelongToTheEmptyTable() {
        ErisConfigFile config = ErisConfigFile.parse("mirror = \"x\"\n[a]\nmirror = \"y\"\n");

        assertThat(config.getString("", "mirror")).contains("x");
        assertThat(config.getString("a", "mirror")).contains("y");
    }

    @Test
    void stringsDecodeEscapesAndLiterals() {
        ErisConfigFile config =
                ErisConfigFile.parse(
                        "[t]\na = \"p\\\\q \\\"r\\\" \\u00e9\"\nb = 'C:\\path'\nc = \"x # y\" # z\n");

        assertThat(config.getString("t", "a")).contains("p\\q \"r\" \u00e9");
        assertThat(config.getString("t", "b")).contains("C:\\path");
        assertThat(config.getString("t", "c")).contains("x # y");
    }

    @Test
    void integersAcceptSignsAndUnderscores() {
        ErisConfigFile config = ErisConfigFile.parse("[t]\na = 180\nb = 1_000\nc = -5\nd = 1.5\n");

        assertThat(config.getInteger("t", "a")).contains(180L);
        assertThat(config.getInt("t", "b", 0)).isEqualTo(1000);
        assertThat(config.getInt("t", "c", 0)).isEqualTo(-5);
        assertThat(config.getInt("t", "d", 7)).isEqualTo(7);
        assertThatThrownBy(() -> config.getInteger("t", "d")).isInstanceOf(TypeMismatch.class);
    }

    @Test
    void arraysOfStringsMaySpanLinesAndCarryCommentsAndATrailingComma() {
        ErisConfigFile config =
                ErisConfigFile.parse(
                        "[plugins]\nnms-plugins = [\n  \"WorldEdit\", # first\n  'Citizens',\n]\n"
                                + "after = true\n");

        assertThat(config.getStringList("plugins", "nms-plugins"))
                .contains(List.of("WorldEdit", "Citizens"));
        assertThat(config.entries().get(0).line()).isEqualTo(2);
        assertThat(config.entries().get(0).endLine()).isEqualTo(5);
        assertThat(config.getBoolean("plugins", "after")).contains(true);
        assertThat(ErisConfigFile.parse("[p]\na = []\n").getStringList("p", "a"))
                .contains(List.of());
    }

    @Test
    void aSquareBracketInsideAStringDoesNotEndAnArray() {
        ErisConfigFile config = ErisConfigFile.parse("[p]\na = [\"x]\", \"y\"]\nb = 1\n");

        assertThat(config.getStringList("p", "a")).contains(List.of("x]", "y"));
        assertThat(config.getInt("p", "b", 0)).isEqualTo(1);
    }

    @Test
    void strictGettersThrowOnTheWrongTypeAndLenientOnesFallBack() {
        ErisConfigFile config =
                ErisConfigFile.parse("[p]\nflag = \"yes\"\nname = true\nlist = [1, 2]\nnum = x\n");

        assertThatThrownBy(() -> config.getBoolean("p", "flag"))
                .isInstanceOf(TypeMismatch.class)
                .hasMessage("[p] flag must be true or false, got \"yes\"");
        assertThatThrownBy(() -> config.getString("p", "name"))
                .isInstanceOf(TypeMismatch.class)
                .hasMessageContaining("a string");
        assertThatThrownBy(() -> config.getStringList("p", "list"))
                .isInstanceOf(TypeMismatch.class);
        assertThat(config.getBoolean("p", "flag", true)).isTrue();
        assertThat(config.getString("p", "name", "d")).isEqualTo("d");
        assertThat(config.getStringList("p", "list", List.of("f"))).containsExactly("f");
        assertThat(config.getInt("p", "num", 3)).isEqualTo(3);
    }

    @Test
    void unsupportedValuesAreKeptRawAndNeverRewritten() {
        ErisConfigFile config =
                ErisConfigFile.parse(
                        "[p]\ninline = { a = 1 }\nfloaty = 1.5\nmulti = \"\"\"\nx\n\"\"\"\n");

        assertThat(config.raw("p", "inline")).contains("{ a = 1 }");
        assertThat(config.entries()).filteredOn(e -> !e.supported()).hasSize(3);
        assertThat(config.entries().get(2).endLine()).isEqualTo(6);
    }

    @Test
    void badLinesAreProblemsNotExceptions() {
        ErisConfigFile config =
                ErisConfigFile.parse("[ok]\nnot a pair\n[bad\na.b = 1\n[ok2]\nx = [\"u\"\n");

        assertThat(config.problems()).hasSize(3);
        assertThat(config.problems().get(0)).startsWith("line 2:");
        assertThat(config.problems().get(1)).startsWith("line 3:");
    }

    @Test
    void aDuplicateKeyKeepsTheFirstAndIsReported() {
        ErisConfigFile config = ErisConfigFile.parse("[p]\na = 1\na = 2\n");

        assertThat(config.getInt("p", "a", 0)).isEqualTo(1);
        assertThat(config.problems()).singleElement().asString().contains("duplicate key");
    }

    @Test
    void unknownKeysAreReportedOnlyUnderKnownTables() {
        ErisConfigFile config =
                ErisConfigFile.parse(
                        "[spark]\nenabled = true\nfast = true\n[mine]\nx = 1\n[commands]\nplugin-overrides-mod = true\nnope = 1\n");

        assertThat(config.unknownKeys()).containsExactly("spark.fast", "commands.nope");
    }

    @Test
    void crlfFilesParseLikeLfFiles() {
        ErisConfigFile config = ErisConfigFile.parse("[spark]\r\nenabled = false\r\n");

        assertThat(config.getBoolean("spark", "enabled")).contains(false);
        assertThat(config.problems()).isEmpty();
    }

    @Test
    void readingAMissingFileGivesAnEmptyConfiguration() throws IOException {
        assertThat(ErisConfigFile.read(dir.resolve("missing.toml")).entries()).isEmpty();
    }

    // ---- Writing: pure -------------------------------------------------------------------

    private static String edit(String text, String table, String key, Value value) {
        return ErisConfigFile.edited(text, List.of(new Edit(table, key, value)));
    }

    @Test
    void replacesAValueInPlaceAndKeepsTheTrailingComment() {
        String text = "# top\n[spark]\n# about\nenabled = true   # keep me\n\n[other]\nx = 1\n";

        assertThat(edit(text, "spark", "enabled", Value.ofBoolean(false)))
                .isEqualTo(
                        "# top\n[spark]\n# about\nenabled = false   # keep me\n\n[other]\nx = 1\n");
    }

    @Test
    void replacingKeepsIndentationAndSpacingAroundTheEquals() {
        assertThat(edit("[a]\n  k  =  1\n", "a", "k", Value.ofInteger(2)))
                .isEqualTo("[a]\n  k  =  2\n");
    }

    @Test
    void replacesAMultiLineArrayWithOneLine() {
        String text = "[plugins]\nnms-plugins = [\n  \"A\",\n  \"B\",\n] # note\nnext = 1\n";

        assertThat(edit(text, "plugins", "nms-plugins", Value.ofStringList(List.of("C"))))
                .isEqualTo("[plugins]\nnms-plugins = [\"C\"] # note\nnext = 1\n");
    }

    @Test
    void insertsAMissingKeyAtTheEndOfItsTable() {
        String text = "[a]\nx = 1\n# about y\n\n[b]\nz = 2\n";

        assertThat(edit(text, "a", "y", Value.ofInteger(5)))
                .isEqualTo("[a]\nx = 1\ny = 5\n# about y\n\n[b]\nz = 2\n");
    }

    @Test
    void insertsIntoAnEmptyTableAfterItsCommentsButBeforeTheNextTablesComment() {
        String text = "[a]\n# about k\n# k = 1\n\n# the b table\n[b]\nz = 2\n";

        assertThat(edit(text, "a", "k", Value.ofInteger(7)))
                .isEqualTo("[a]\n# about k\n# k = 1\nk = 7\n\n# the b table\n[b]\nz = 2\n");
    }

    @Test
    void appendsAMissingTableAfterABlankLine() {
        assertThat(edit("[a]\nx = 1\n", "n", "k", Value.ofString("v")))
                .isEqualTo("[a]\nx = 1\n\n[n]\nk = \"v\"\n");
    }

    @Test
    void aKnownKeyInsertedIntoAnExistingFileBringsItsComment() {
        String result = edit("[a]\nx = 1\n", "libraries", "offline", Value.ofBoolean(true));

        assertThat(result)
                .contains("# [libraries] How the libraries a plugin declares")
                .contains("# Type: boolean\n# Allowed: true, false\n# Default: false")
                .endsWith("offline = true\n");
        assertThat(ErisConfigFile.parse(result).getBoolean("libraries", "offline")).contains(true);
    }

    @Test
    void insertsARootKeyBeforeTheFirstTable() {
        assertThat(edit("# c\n[a]\nx = 1\n", "", "r", Value.ofInteger(1)))
                .isEqualTo("# c\nr = 1\n\n[a]\nx = 1\n");
    }

    @Test
    void editsAnEmptyTextIntoAFile() {
        assertThat(edit("", "a", "k", Value.ofBoolean(true))).isEqualTo("[a]\nk = true\n");
    }

    @Test
    void keepsCrlfLineEndsAndAMissingFinalNewline() {
        assertThat(edit("[a]\r\nk = 1\r\n", "a", "k", Value.ofInteger(2)))
                .isEqualTo("[a]\r\nk = 2\r\n");
        assertThat(edit("[a]\nk = 1", "a", "j", Value.ofInteger(2))).isEqualTo("[a]\nk = 1\nj = 2");
    }

    @Test
    void severalEditsApplyInOrder() {
        String result =
                ErisConfigFile.edited(
                        "[a]\nx = 1\n",
                        List.of(
                                new Edit("a", "x", Value.ofInteger(2)),
                                new Edit("a", "y", Value.ofInteger(3)),
                                new Edit("b", "z", Value.ofBoolean(true))));

        assertThat(result).isEqualTo("[a]\nx = 2\ny = 3\n\n[b]\nz = true\n");
    }

    @Test
    void valuesRoundTripThroughTheGetters() {
        String text =
                ErisConfigFile.edited(
                        "",
                        List.of(
                                new Edit("t", "s", Value.ofString("a\"b\\c\n#d")),
                                new Edit("t", "l", Value.ofStringList(List.of("x", "y z"))),
                                new Edit("t", "i", Value.ofInteger(-3)),
                                new Edit("t", "b", Value.ofBoolean(false))));
        ErisConfigFile config = ErisConfigFile.parse(text);

        assertThat(config.getString("t", "s")).contains("a\"b\\c\n#d");
        assertThat(config.getStringList("t", "l")).contains(List.of("x", "y z"));
        assertThat(config.getInteger("t", "i")).contains(-3L);
        assertThat(config.getBoolean("t", "b")).contains(false);
        assertThat(config.problems()).isEmpty();
    }

    @Test
    void refusesToRewriteAValueItDoesNotUnderstandAndBadNames() {
        assertThatThrownBy(() -> edit("[a]\nk = { x = 1 }\n", "a", "k", Value.ofInteger(1)))
                .isInstanceOf(ErisConfigFile.EditFailure.class);
        assertThatThrownBy(() -> edit("", "a b", "k", Value.ofInteger(1)))
                .isInstanceOf(ErisConfigFile.EditFailure.class);
        assertThat(edit("", "a", "k=1", Value.ofInteger(1))).contains("\"k=1\" = 1");
        assertThatThrownBy(() -> Value.ofRaw("a\nb")).isInstanceOf(IllegalArgumentException.class);
    }

    // ---- Writing: files ------------------------------------------------------------------

    @Test
    void setWritesTheFileAndLeavesNoTemporaryFileBehind() throws IOException {
        Path file = dir.resolve("eris.toml");
        Files.writeString(file, "# mine\n[spark]\nenabled = true # note\n");

        assertThat(ErisConfigFile.set(file, "spark", "enabled", Value.ofBoolean(false))).isTrue();

        assertThat(Files.readString(file)).isEqualTo("# mine\n[spark]\nenabled = false # note\n");
        try (Stream<Path> files = Files.list(dir)) {
            assertThat(files.map(p -> p.getFileName().toString()))
                    .containsExactlyInAnyOrder("eris.toml", "eris.toml.lock");
        }
    }

    @Test
    void setOverAnExistingFileWorksRepeatedly() throws IOException {
        // The move over an existing file is the step that differs between Windows and Linux.
        Path file = dir.resolve("eris.toml");
        Files.writeString(file, "[a]\nk = 0\n");

        for (int i = 1; i <= 20; i++) {
            assertThat(ErisConfigFile.set(file, "a", "k", Value.ofInteger(i))).isTrue();
        }

        assertThat(Files.readString(file)).isEqualTo("[a]\nk = 20\n");
    }

    @Test
    void setOnAMissingFileCreatesTheDocumentedDefaultWithTheValue() throws IOException {
        Path file = dir.resolve("eris.toml");

        assertThat(ErisConfigFile.set(file, "bukkit", "spawn-radius", Value.ofInteger(32)))
                .isTrue();

        String text = Files.readString(file);
        assertThat(text).startsWith("# Eris configuration");
        ErisConfigFile config = ErisConfigFile.parse(text);
        assertThat(config.getInt("bukkit", "spawn-radius", -1)).isEqualTo(32);
        assertThat(config.problems()).isEmpty();
        // Inserted once, inside its own table (after the last key, before the next header), and
        // the documented commented example is still there.
        assertThat(text).contains("# spawn-radius = 16\n");
        assertThat(text.split("\nspawn-radius = 32\n", -1)).hasSize(2);
        assertThat(text.indexOf("\nspawn-radius = 32\n"))
                .isGreaterThan(text.indexOf("\n[bukkit]\n"))
                .isLessThan(text.indexOf("\n[bukkit.spawn-limits]\n"));
        assertThat(
                        ErisConfigFile.parse(text).entries().stream()
                                .filter(e -> e.key().equals("spawn-radius")))
                .hasSize(1);
    }

    @Test
    void aFailedSetLeavesTheFileUnchangedAndLogsSevere() throws IOException {
        Path file = dir.resolve("eris.toml");
        String original = "[a]\nk = { inline = true }\n";
        Files.writeString(file, original);
        List<LogRecord> records = new ArrayList<>();
        Logger logger = Logger.getLogger("Eris");
        Handler handler =
                new Handler() {
                    @Override
                    public void publish(LogRecord record) {
                        records.add(record);
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        logger.addHandler(handler);
        try {
            assertThat(ErisConfigFile.set(file, "a", "k", Value.ofInteger(1))).isFalse();
        } finally {
            logger.removeHandler(handler);
        }

        assertThat(Files.readString(file)).isEqualTo(original);
        assertThat(records)
                .singleElement()
                .satisfies(r -> assertThat(r.getLevel()).isEqualTo(Level.SEVERE));
        try (Stream<Path> files = Files.list(dir)) {
            assertThat(files.count()).isEqualTo(2); // eris.toml and its lock file
        }
    }

    @Test
    void aWriteThatCannotMoveLeavesNoTemporaryFile() throws IOException {
        // A directory where the file should be: the read fails the regular-file test, the move
        // fails.
        Path file = dir.resolve("eris.toml");
        Files.createDirectory(file);
        Files.writeString(file.resolve("keep"), "x");
        Logger logger = Logger.getLogger("Eris");
        logger.setUseParentHandlers(false);
        try {
            assertThat(ErisConfigFile.set(file, "a", "k", Value.ofInteger(1))).isFalse();
        } finally {
            logger.setUseParentHandlers(true);
        }

        assertThat(file.resolve("keep")).exists();
        try (Stream<Path> files = Files.list(dir)) {
            assertThat(files.map(p -> p.getFileName().toString()))
                    .containsExactlyInAnyOrder("eris.toml", "eris.toml.lock");
        }
    }

    @Test
    void concurrentSetsAreSerialisedAndNoneIsLost() throws Exception {
        Path file = dir.resolve("eris.toml");
        Files.writeString(file, "# keep\n[a]\n");
        try (ExecutorService pool = Executors.newFixedThreadPool(8)) {
            List<Future<Boolean>> results =
                    IntStream.range(0, 40)
                            .mapToObj(i ->
                                    pool.submit(() ->
                                            ErisConfigFile.set(
                                                    file, "a", "k" + i, Value.ofInteger(i))))
                            .toList();
            for (Future<Boolean> result : results) {
                assertThat(result.get()).isTrue();
            }
        }

        ErisConfigFile config = ErisConfigFile.read(file);
        assertThat(config.entries()).hasSize(40);
        assertThat(Files.readString(file, StandardCharsets.UTF_8)).startsWith("# keep\n[a]\n");
    }

    @Test
    void twoCopiesOfTheClassInOneJvmLoseNoUpdate() throws Exception {
        Path file = dir.resolve("eris.toml");
        Files.writeString(file, "[a]\n");
        java.net.URL location =
                ErisConfigFile.class.getProtectionDomain().getCodeSource().getLocation();
        try (java.net.URLClassLoader one =
                        new java.net.URLClassLoader(
                                new java.net.URL[] {location},
                                ClassLoader.getPlatformClassLoader());
                java.net.URLClassLoader two =
                        new java.net.URLClassLoader(
                                new java.net.URL[] {location},
                                ClassLoader.getPlatformClassLoader());
                ExecutorService pool = Executors.newFixedThreadPool(8)) {
            Class<?> a = one.loadClass(ErisConfigFile.class.getName());
            Class<?> b = two.loadClass(ErisConfigFile.class.getName());
            assertThat(a).isNotSameAs(b).isNotSameAs(ErisConfigFile.class);
            List<Future<Boolean>> results = new ArrayList<>();
            for (int i = 0; i < 200; i++) {
                results.add(
                        pool.submit(() -> setThrough(a, file, "a" + java.util.UUID.randomUUID())));
                results.add(
                        pool.submit(() -> setThrough(b, file, "b" + java.util.UUID.randomUUID())));
            }
            for (Future<Boolean> result : results) {
                assertThat(result.get()).isTrue();
            }
        }

        ErisConfigFile config = ErisConfigFile.read(file);
        assertThat(config.entries()).hasSize(400);
        assertThat(config.problems()).isEmpty();
    }

    private static boolean setThrough(Class<?> copy, Path file, String key) throws Exception {
        Class<?> value = copy.getClassLoader().loadClass(ErisConfigFile.class.getName() + "$Value");
        Object v = value.getMethod("ofInteger", long.class).invoke(null, 1L);
        return (boolean)
                copy.getMethod("set", Path.class, String.class, String.class, value)
                        .invoke(null, file, "a", key, v);
    }

    @Test
    void aLockHeldElsewhereMakesSetFailAfterTheTimeoutWithoutWriting() throws IOException {
        Path file = dir.resolve("eris.toml");
        Files.writeString(file, "[a]\nk = 1\n");
        long previous = ErisConfigFile.lockTimeoutMillis;
        ErisConfigFile.lockTimeoutMillis = 200;
        Logger logger = Logger.getLogger("Eris");
        logger.setUseParentHandlers(false);
        try (java.nio.channels.FileChannel held =
                        java.nio.channels.FileChannel.open(
                                dir.resolve("eris.toml.lock"),
                                java.nio.file.StandardOpenOption.CREATE,
                                java.nio.file.StandardOpenOption.WRITE);
                java.nio.channels.FileLock lock = held.lock()) {
            assertThat(lock.isValid()).isTrue();
            assertThat(ErisConfigFile.set(file, "a", "k", Value.ofInteger(2))).isFalse();
        } finally {
            ErisConfigFile.lockTimeoutMillis = previous;
            logger.setUseParentHandlers(true);
        }

        assertThat(Files.readString(file)).isEqualTo("[a]\nk = 1\n");
        assertThat(dir.resolve("eris.toml.lock")).exists();
        assertThat(ErisConfigFile.set(file, "a", "k", Value.ofInteger(3))).isTrue();
        assertThat(dir.resolve("eris.toml.lock")).exists();
    }

    @Test
    void aLeadingBomIsIgnoredOnReadAndKeptOnWrite() {
        String text = "\uFEFF[spark]\nenabled = true\n";
        ErisConfigFile config = ErisConfigFile.parse(text);

        assertThat(config.problems()).isEmpty();
        assertThat(config.getBoolean("spark", "enabled")).contains(true);
        assertThat(edit(text, "spark", "enabled", Value.ofBoolean(false)))
                .isEqualTo("\uFEFF[spark]\nenabled = false\n");
        assertThat(edit(text, "other", "x", Value.ofInteger(1)))
                .isEqualTo("\uFEFF[spark]\nenabled = true\n\n[other]\nx = 1\n");
    }

    @Test
    void unsupportedHeadersOwnTheirKeysAndNeverGetADuplicateTable() {
        String text = "[[spark]]\nenabled = false\n[[x]]\ny = 1\n";
        ErisConfigFile config = ErisConfigFile.parse(text);

        assertThat(config.entries()).isEmpty();
        assertThat(config.problems()).hasSize(2);
        assertThatThrownBy(() -> edit(text, "spark", "enabled", Value.ofBoolean(true)))
                .isInstanceOf(ErisConfigFile.EditFailure.class);
        assertThatThrownBy(() -> edit(text, "x", "y", Value.ofInteger(2)))
                .isInstanceOf(ErisConfigFile.EditFailure.class);
        assertThat(edit(text, "other", "k", Value.ofInteger(1))).endsWith("[other]\nk = 1\n");
    }

    @Test
    void keysAfterAnUnsupportedHeaderAreNotAttributedToThePreviousTable() {
        ErisConfigFile config = ErisConfigFile.parse("[a]\nx = 1\n[[b]]\ny = 2\n");

        assertThat(config.contains("a", "y")).isFalse();
        assertThat(config.entries()).hasSize(1);
    }

    @Test
    void onlyLfAndCrlfEndALine() {
        ErisConfigFile config = ErisConfigFile.parse("[t]\ns = \"a\u2028b\u0085c\u2029d\"\n");

        assertThat(config.getString("t", "s")).contains("a\u2028b\u0085c\u2029d");
        assertThat(config.problems()).isEmpty();
    }

    @Test
    void eachLineKeepsItsOwnLineEnd() {
        assertThat(edit("[a]\r\nx = 1\ny = 2\r\n", "a", "x", Value.ofInteger(5)))
                .isEqualTo("[a]\r\nx = 5\ny = 2\r\n");
        assertThat(edit("[a]\r\nx = 1\ny = 2\n[b]\r\nz = 1\r\n", "a", "w", Value.ofInteger(5)))
                .isEqualTo("[a]\r\nx = 1\ny = 2\nw = 5\n[b]\r\nz = 1\r\n");
    }

    @Test
    void aReplacedFileKeepsItsPermissions() throws IOException {
        Path file = dir.resolve("eris.toml");
        Files.writeString(file, "[a]\nk = 1\n");
        try {
            java.util.Set<java.nio.file.attribute.PosixFilePermission> mode =
                    java.nio.file.attribute.PosixFilePermissions.fromString("rw-r--r--");
            Files.setPosixFilePermissions(file, mode);
            assertThat(ErisConfigFile.set(file, "a", "k", Value.ofInteger(2))).isTrue();
            assertThat(Files.getPosixFilePermissions(file)).isEqualTo(mode);
        } catch (UnsupportedOperationException windows) {
            assertThat(ErisConfigFile.set(file, "a", "k", Value.ofInteger(2))).isTrue();
        }
    }

    // ---- Quoted table segments and keys (ADR-032 Amendment A) ---------------------------

    private static final String FLY = "permissions.nodes.\"essentials.fly\"";

    @Test
    void quotedTableSegmentsParseToOneCanonicalTableName() {
        ErisConfigFile config =
                ErisConfigFile.parse(
                        "[permissions.nodes.\"essentials.fly\"]\nvalue = true\n"
                                + "[ \"spark\" ]\nenabled = false\n"
                                + "[a.'b.c'.d]\nk = 1\n");

        assertThat(config.problems()).isEmpty();
        assertThat(config.getBoolean(FLY, "value")).contains(true);
        assertThat(config.getBoolean("spark", "enabled")).contains(false);
        assertThat(config.getInt("a.\"b.c\".d", "k", 0)).isEqualTo(1);
        // The argument may be written in any equivalent form.
        assertThat(config.getBoolean("permissions.nodes.'essentials.fly'", "value")).contains(true);
        assertThat(config.tableLines()).containsKey(FLY);
    }

    @Test
    void aQuotedKeyIsWrittenQuotedAndEscapedAndReadBack() {
        String key = "some \"alias\" \\ x";
        String text = edit("", "commands.aliases", key, Value.ofStringList(List.of("version $1-")));

        assertThat(text).contains("\"some \\\"alias\\\" \\\\ x\" = [\"version $1-\"]");
        ErisConfigFile config = ErisConfigFile.parse(text);
        assertThat(config.problems()).isEmpty();
        assertThat(config.getStringList("commands.aliases", key)).contains(List.of("version $1-"));
        assertThat(edit(text, "commands.aliases", key, Value.ofStringList(List.of("v"))))
                .contains("= [\"v\"]")
                .doesNotContain("version");
    }

    @Test
    void aQuotedTableIsAppendedOnceAndASecondSetReplacesInPlace() {
        String once = edit("[a]\nx = 1\n", FLY, "value", Value.ofBoolean(true));
        String twice = edit(once, FLY, "value", Value.ofBoolean(false));
        String other = edit(twice, FLY, "other", Value.ofInteger(2));

        assertThat(once).endsWith("\n[permissions.nodes.\"essentials.fly\"]\nvalue = true\n");
        assertThat(twice).endsWith("value = false\n");
        assertThat(other).endsWith("value = false\nother = 2\n");
        assertThat(other.split("\\[permissions", -1)).hasSize(2);
        assertThat(ErisConfigFile.parse(other).problems()).isEmpty();
    }

    @Test
    void aSecondSetThroughAnEquivalentSpellingDoesNotDuplicateTheTable() {
        String text = "[permissions.nodes.'essentials.fly']\nvalue = true\n";

        String result = edit(text, FLY, "value", Value.ofBoolean(false));

        assertThat(result).isEqualTo("[permissions.nodes.'essentials.fly']\nvalue = false\n");
    }

    @Test
    void anInvalidTableSpellingIsAnEditFailure() {
        assertThatThrownBy(() -> edit("", "a..b", "k", Value.ofInteger(1)))
                .isInstanceOf(ErisConfigFile.EditFailure.class);
        assertThatThrownBy(() -> edit("", "a.\"unterminated", "k", Value.ofInteger(1)))
                .isInstanceOf(ErisConfigFile.EditFailure.class);
        assertThatThrownBy(() -> edit("", "a", "", Value.ofInteger(1)))
                .isInstanceOf(ErisConfigFile.EditFailure.class);
    }
}
