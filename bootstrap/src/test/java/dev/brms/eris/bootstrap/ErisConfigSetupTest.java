// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.meta.config.ErisConfigFile;
import dev.brms.eris.meta.config.ErisConfigTemplate;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ErisConfigSetupTest {

    @TempDir Path root;

    private final ByteArrayOutputStream console = new ByteArrayOutputStream();

    private List<String> run() {
        return runWith(java.nio.file.Files::move);
    }

    private List<String> runWith(ErisConfigSetup.Mover mover) {
        new ErisConfigSetup(
                        new ServerDirectory(root),
                        new PrintStream(console, true, StandardCharsets.UTF_8),
                        mover)
                .run();
        return console.toString(StandardCharsets.UTF_8).lines().toList();
    }

    private Path toml() {
        return root.resolve("eris.toml");
    }

    private Path old(String name) throws IOException {
        Path dir = root.resolve("config/eris");
        Files.createDirectories(dir);
        return dir.resolve(name);
    }

    private ErisConfigFile config() throws IOException {
        return ErisConfigFile.read(toml());
    }

    @Test
    void aFirstStartWithNothingWritesTheCommentedDefaultAndPrintsNothing() throws IOException {
        assertThat(run()).isEmpty();

        assertThat(Files.readString(toml())).isEqualTo(ErisConfigTemplate.defaultText());
        assertThat(root.resolve("config")).doesNotExist();
        assertThat(root.resolve("bukkit.yml")).doesNotExist();
    }

    @Test
    void anExistingFileIsNeverRewrittenWhenThereIsNothingToMigrate() throws IOException {
        Files.writeString(toml(), "[spark]\nenabled = false\n");

        assertThat(run()).isEmpty();

        assertThat(Files.readString(toml())).isEqualTo("[spark]\nenabled = false\n");
    }

    @Test
    void foldsEachOldFileIntoItsTableRenamesItAndLogsOneInfoLine() throws IOException {
        Files.writeString(
                old("commands.toml"),
                "# my choice\nplugin-overrides-vanilla = false\nplugin-overrides-mod = true # yes\n");
        Files.writeString(
                old("libraries.toml"),
                "mirror = \"https://m.example/maven\"\nconnect-timeout-seconds = 5\noffline = true\n");
        Files.writeString(
                old("nms-plugins.txt"), "# granted\nCitizens\n\nworldedit # fine\ncitizens\n");

        List<String> lines = run();

        assertThat(lines)
                .containsExactly(
                        "[Eris] INFO migrated config/eris/commands.toml into eris.toml",
                        "[Eris] INFO migrated config/eris/libraries.toml into eris.toml",
                        "[Eris] INFO migrated config/eris/nms-plugins.txt into eris.toml");
        ErisConfigFile config = config();
        assertThat(config.getBoolean("commands", "plugin-overrides-vanilla")).contains(false);
        assertThat(config.getBoolean("commands", "plugin-overrides-mod")).contains(true);
        assertThat(config.getString("libraries", "mirror")).contains("https://m.example/maven");
        assertThat(config.getInt("libraries", "connect-timeout-seconds", -1)).isEqualTo(5);
        assertThat(config.getInt("libraries", "request-timeout-seconds", -1)).isEqualTo(180);
        assertThat(config.getBoolean("libraries", "offline")).contains(true);
        assertThat(config.getStringList("plugins", "nms-plugins"))
                .contains(List.of("Citizens", "worldedit"));
        assertThat(config.problems()).isEmpty();
        assertThat(Files.readString(toml())).contains("# Eris configuration");
        for (String name : List.of("commands.toml", "libraries.toml", "nms-plugins.txt")) {
            assertThat(root.resolve("config/eris/" + name)).doesNotExist();
            assertThat(root.resolve("config/eris/" + name + ".migrated")).exists();
        }
    }

    @Test
    void aKeyAlreadyInErisTomlWinsOverTheOldFile() throws IOException {
        Files.writeString(
                toml(),
                "[commands]\nplugin-overrides-vanilla = true\n[plugins]\nnms-plugins = [\"Mine\"]\n");
        Files.writeString(
                old("commands.toml"),
                "plugin-overrides-vanilla = false\nplugin-overrides-mod = true\n");
        Files.writeString(old("nms-plugins.txt"), "Other\n");

        run();

        ErisConfigFile config = config();
        assertThat(config.getBoolean("commands", "plugin-overrides-vanilla")).contains(true);
        assertThat(config.getBoolean("commands", "plugin-overrides-mod")).contains(true);
        assertThat(config.getStringList("plugins", "nms-plugins")).contains(List.of("Mine"));
        assertThat(root.resolve("config/eris/commands.toml.migrated")).exists();
        assertThat(root.resolve("config/eris/nms-plugins.txt.migrated")).exists();
    }

    @Test
    void migrationIntoAnExistingFileKeepsItsCommentsAndAddsTheMissingTable() throws IOException {
        String mine = "# my server\n[spark]\nenabled = false # no profiler\n";
        Files.writeString(toml(), mine);
        Files.writeString(old("libraries.toml"), "offline = true\n");

        run();

        String text = Files.readString(toml());
        assertThat(text).startsWith(mine);
        assertThat(text).contains("# [libraries] How the libraries").endsWith("offline = true\n");
    }

    @Test
    void theSecondStartMigratesNothingAndPrintsNothing() throws IOException {
        Files.writeString(old("commands.toml"), "plugin-overrides-mod = true\n");
        run();
        String after = Files.readString(toml());
        console.reset();

        assertThat(run()).isEmpty();

        assertThat(Files.readString(toml())).isEqualTo(after);
    }

    @Test
    void aMalformedOldFileWarnsOnceChangesNothingAndStaysInPlace() throws IOException {
        Path commands = old("commands.toml");
        Files.writeString(commands, "plugin-overrides-mod true\n");

        List<String> lines = run();

        assertThat(lines).hasSize(1);
        assertThat(lines.get(0))
                .startsWith(
                        "[Eris] WARN could not migrate config/eris/commands.toml into eris.toml")
                .contains("Its settings are NOT applied")
                .endsWith("the migration is tried again at every start.");
        assertThat(commands).exists();
        assertThat(root.resolve("config/eris/commands.toml.migrated")).doesNotExist();
        assertThat(config().getBoolean("commands", "plugin-overrides-mod")).contains(false);
    }

    @Test
    void oneBadOldFileDoesNotBlockTheOthers() throws IOException {
        Files.writeString(old("commands.toml"), "not toml at all\n");
        Files.writeString(old("libraries.toml"), "offline = true\n");

        List<String> lines = run();

        assertThat(lines).hasSize(2);
        assertThat(lines.get(0)).contains("WARN could not migrate config/eris/commands.toml");
        assertThat(lines.get(1))
                .isEqualTo("[Eris] INFO migrated config/eris/libraries.toml into eris.toml");
        assertThat(config().getBoolean("libraries", "offline")).contains(true);
    }

    @Test
    void whenErisTomlCannotBeWrittenTheOldFileIsKept() throws IOException {
        // A directory named eris.toml: reading and writing the file both fail.
        Files.createDirectory(toml());
        Path libraries = old("libraries.toml");
        Files.writeString(libraries, "offline = true\n");

        List<String> lines = run();

        assertThat(lines).hasSize(1).allSatisfy(l -> assertThat(l).startsWith("[Eris] WARN"));
        assertThat(libraries).exists();
    }

    @Test
    void anExistingBukkitYmlIsIgnoredAndMentionedOnlyWhenAMigrationHappens() throws IOException {
        Files.writeString(root.resolve("bukkit.yml"), "settings:\n  spawn-radius: 20\n");

        assertThat(run()).isEmpty();

        Files.writeString(old("commands.toml"), "plugin-overrides-mod = true\n");
        List<String> lines = run();

        assertThat(lines).hasSize(2);
        assertThat(lines.get(1)).startsWith("[Eris] INFO bukkit.yml is ignored");
        assertThat(config().contains("bukkit", "spawn-radius")).isFalse();
        assertThat(Files.readString(root.resolve("bukkit.yml"))).contains("spawn-radius: 20");
    }

    @Test
    void unknownKeysAndUnreadableLinesAreReportedOnce() throws IOException {
        Files.writeString(toml(), "[spark]\nenabled = true\nturbo = 1\nbroken line\n");

        List<String> lines = run();

        assertThat(lines)
                .containsExactly(
                        "[Eris] WARN eris.toml: line 4: expected key = value, got: broken line; ignored",
                        "[Eris] WARN eris.toml: unknown key spark.turbo; ignored");
    }

    @Test
    void aFailureBetweenTheWriteAndTheRenameLosesNothingAndTheNextStartCompletesIt()
            throws IOException {
        Files.writeString(toml(), "# mine\n[spark]\nenabled = false\n");
        Path libraries = old("libraries.toml");
        Files.writeString(libraries, "offline = true\nmirror = \"https://m.example\"\n");
        Path nms = old("nms-plugins.txt");
        Files.writeString(nms, "\uFEFFCitizens\n");

        // First start: the process dies (here: the rename throws) right after eris.toml was
        // written.
        List<String> first =
                runWith((from, to) -> {
                    throw new IOException("simulated crash");
                });

        assertThat(first).hasSize(2).allSatisfy(l -> assertThat(l).startsWith("[Eris] WARN"));
        assertThat(libraries).exists();
        assertThat(nms).exists();
        ErisConfigFile afterCrash = config();
        assertThat(afterCrash.getBoolean("libraries", "offline")).contains(true);
        assertThat(afterCrash.getStringList("plugins", "nms-plugins"))
                .contains(List.of("Citizens"));
        String written = Files.readString(toml());
        console.reset();

        // Second start: nothing to write, the renames are completed.
        List<String> second = run();

        assertThat(second)
                .containsExactly(
                        "[Eris] INFO migrated config/eris/libraries.toml into eris.toml",
                        "[Eris] INFO migrated config/eris/nms-plugins.txt into eris.toml");
        assertThat(Files.readString(toml())).isEqualTo(written);
        assertThat(libraries).doesNotExist();
        assertThat(root.resolve("config/eris/libraries.toml.migrated")).exists();
        assertThat(root.resolve("config/eris/nms-plugins.txt.migrated")).exists();
    }

    @Test
    void anExistingMigratedFileIsNeverOverwritten() throws IOException {
        Files.writeString(old("libraries.toml.migrated"), "older\n");
        Files.writeString(old("libraries.toml"), "offline = true\n");

        run();

        assertThat(root.resolve("config/eris/libraries.toml.migrated")).hasContent("older\n");
        assertThat(root.resolve("config/eris/libraries.toml.migrated.1"))
                .hasContent("offline = true\n");
    }

    @Test
    void aByteOrderMarkInAnOldFileIsNotAFailure() throws IOException {
        Files.writeString(old("commands.toml"), "\uFEFFplugin-overrides-mod = true\n");

        assertThat(run())
                .containsExactly("[Eris] INFO migrated config/eris/commands.toml into eris.toml");
        assertThat(config().getBoolean("commands", "plugin-overrides-mod")).contains(true);
    }

    @Test
    void aWriteThatFailsLeavesTheOldFileAndErisTomlAsTheyWereAndLogsNothingToJul()
            throws IOException {
        // The key name is valid in the old file but cannot be written by name, so the edit fails.
        Files.writeString(toml(), "# mine\n[spark]\nenabled = false\n");
        Path libraries = old("libraries.toml");
        Files.writeString(libraries, "\"two words\" = 1\n");

        List<String> lines = runRecordingJul();

        assertThat(lines).singleElement().asString().startsWith("[Eris] WARN could not migrate");
        assertThat(libraries).hasContent("\"two words\" = 1\n");
        assertThat(root.resolve("config/eris/libraries.toml.migrated")).doesNotExist();
        assertThat(Files.readString(toml())).isEqualTo("# mine\n[spark]\nenabled = false\n");
        assertThat(jul).isEmpty();
    }

    private final List<java.util.logging.LogRecord> jul = new java.util.ArrayList<>();

    private List<String> runRecordingJul() {
        java.util.logging.Handler handler =
                new java.util.logging.Handler() {
                    @Override
                    public void publish(java.util.logging.LogRecord record) {
                        jul.add(record);
                    }

                    @Override
                    public void flush() {}

                    @Override
                    public void close() {}
                };
        java.util.logging.Logger logger = java.util.logging.Logger.getLogger("Eris");
        logger.addHandler(handler);
        try {
            return run();
        } finally {
            logger.removeHandler(handler);
        }
    }
}
