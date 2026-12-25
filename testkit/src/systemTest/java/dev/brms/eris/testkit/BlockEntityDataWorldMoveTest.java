// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * ADR-019 Amendment A: the plugin data of signs, chests and hoppers stays with the world when the
 * server that runs it changes: Paper to Eris and back, Eris with, without and again with plugins,
 * and Eris to official NeoForge and back, where it is lost in every chunk official NeoForge loads.
 */
class BlockEntityDataWorldMoveTest {

    private static final Duration STEP = Duration.ofSeconds(60);
    private static final String DATA_ANSWER =
            "has the following block data: .*|Found no elements matching .*";
    private static final Pattern ENTRY = Pattern.compile("\"(blockdata:[a-z_]+)\": \"yes\"");
    private static final String NONE = "Found no elements matching PublicBukkitValues";

    @Test
    void dataMovesFromPaperToErisAndBack() throws Exception {
        PaperReference reference = PaperReference.pinned();
        Path paper = reference.newServer("move-paper", port());
        installPlugin(paper);
        Path eris = TestEnvironment.newServer("move-eris", port());
        TestEnvironment.warmUp(eris, LaunchMode.ERIS, Boots.READY_TIMEOUT);
        installPlugin(eris);
        Map<String, TreeSet<String>> written;

        try (Session server = new Session(paper, reference.command(), "write")) {
            build(server);
            server.run("bd write paper", "blockdata: wrote paper HOPPER .*");
            written = data(server, 800, 800);
            server.stop();
        }
        assertThat(written.values())
                .allSatisfy(keys ->
                        assertThat(keys)
                                .containsExactly("blockdata:live_paper", "blockdata:snap_paper"));

        // Official NeoForge on the same Paper world is the measure of the warnings it causes.
        Path official = TestEnvironment.newServer("move-official", port());
        TestEnvironment.warmUp(official, LaunchMode.OFFICIAL, Boots.READY_TIMEOUT);
        moveWorld(paper, official);
        List<LogEntry> officialLog;
        try (Session server = new Session(official, officialCommand(official), "from-paper")) {
            load(server, 800, 800);
            officialLog = server.stop();
        }
        moveWorld(paper, eris);
        Map<String, TreeSet<String>> extended;
        try (Session server = new Session(eris, erisCommand(eris), "from-paper")) {
            load(server, 800, 800);
            assertThat(data(server, 800, 800)).as("Paper's data read by Eris").isEqualTo(written);
            server.run("bd read moved", "blockdata: moved HOPPER .*snapshot=\\{blockdata:.*");
            server.run("bd write eris", "blockdata: wrote eris HOPPER .*");
            extended = data(server, 800, 800);
            List<LogEntry> moved = server.stop();
            assertThat(ParityComparison.compare(officialLog, moved, true).newProblems())
                    .as("WARN/ERROR on a Paper world that official NeoForge does not log")
                    .isEmpty();
            assertThat(QuietLog.problems(server.lines())).as("Eris log").isEmpty();
        }
        assertThat(extended.values()).allSatisfy(keys -> assertThat(keys).hasSize(4));

        moveWorld(eris, paper);
        try (Session server = new Session(paper, reference.command(), "from-eris")) {
            load(server, 800, 800);
            assertThat(data(server, 800, 800)).as("Eris's data read by Paper").isEqualTo(extended);
            server.run("bd read back", "blockdata: back HOPPER .*blockdata:live_eris=yes.*");
            server.stop();
            assertThat(QuietLog.problems(server.lines())).as("Paper log").isEmpty();
        }
    }

    @Test
    void dataSurvivesAStartWithoutPlugins() throws Exception {
        Path eris = TestEnvironment.newServer("noplugins-eris", port());
        TestEnvironment.warmUp(eris, LaunchMode.ERIS, Boots.READY_TIMEOUT);
        Path plugin = installPlugin(eris);
        Path aside = eris.resolve("blockdata.jar.aside");
        Map<String, TreeSet<String>> written;

        try (Session server = new Session(eris, erisCommand(eris), "with")) {
            build(server);
            server.run("bd write with", "blockdata: wrote with HOPPER .*");
            written = data(server, 800, 800);
            server.stop();
        }
        assertThat(written.values()).allSatisfy(keys -> assertThat(keys).hasSize(2));

        Files.move(plugin, aside);
        try (Session server = new Session(eris, erisCommand(eris), "without")) {
            load(server, 800, 800);
            // Change every block entity and the chunk, so that all of it is saved again.
            server.run(
                    "data merge block 800 100 800 {front_text:{messages:['\"changed\"','\"\"',"
                            + "'\"\"','\"\"']}}",
                    "Modified block data of .*");
            server.run(
                    "item replace block 802 100 800 container.0 with minecraft:stone",
                    "Replaced a slot .*");
            server.run(
                    "item replace block 804 100 800 container.0 with minecraft:dirt",
                    "Replaced a slot .*");
            server.run("setblock 800 101 802 minecraft:stone", "Changed the block.*");
            assertThat(data(server, 800, 800)).isEqualTo(written);
            server.stop();
            assertThat(server.lines()).noneMatch(line -> line.contains("blockdata: "));
            assertThat(QuietLog.problems(server.lines())).as("Eris without plugins").isEmpty();
        }

        Files.move(aside, plugin);
        try (Session server = new Session(eris, erisCommand(eris), "with-again")) {
            load(server, 800, 800);
            assertThat(data(server, 800, 800)).isEqualTo(written);
            server.run(
                    "data get block 800 100 800 front_text.messages[0]",
                    "has the following block data: .*changed.*");
            server.run(
                    "data get block 802 100 800 Items[0].id",
                    "has the following block data: .*minecraft:stone.*");
            server.run("bd read again", "blockdata: again HOPPER .*blockdata:snap_with=yes.*");
            server.stop();
            assertThat(QuietLog.problems(server.lines())).as("Eris log").isEmpty();
        }
    }

    @Test
    void officialNeoForgeLoadsTheWorldAndDropsTheDataOfWhatItSaves() throws Exception {
        Path eris = TestEnvironment.newServer("official-eris", port());
        TestEnvironment.warmUp(eris, LaunchMode.ERIS, Boots.READY_TIMEOUT);
        installPlugin(eris);
        Path official = TestEnvironment.newServer("official-neoforge", port());
        TestEnvironment.warmUp(official, LaunchMode.OFFICIAL, Boots.READY_TIMEOUT);
        List<LogEntry> erisBaseline;
        List<LogEntry> officialBaseline;
        Map<String, TreeSet<String>> written;

        try (Session server = new Session(eris, erisCommand(eris), "baseline")) {
            erisBaseline = server.stop();
        }
        try (Session server = new Session(official, officialCommand(official), "baseline")) {
            officialBaseline = server.stop();
        }
        // Three chunks with the same data: official NeoForge will only read the first, change the
        // second and never load the third.
        try (Session server = new Session(eris, erisCommand(eris), "write")) {
            build(server);
            server.run("bd write one", "blockdata: wrote one HOPPER .*");
            written = data(server, 800, 800);
            for (int chunk : new int[] {848, 896}) {
                load(server, chunk, chunk);
                server.run(
                        "fill "
                                + (chunk - 2)
                                + " 99 "
                                + (chunk - 2)
                                + " "
                                + (chunk + 10)
                                + " 99 "
                                + (chunk + 2)
                                + " minecraft:stone",
                        "[Ff]illed .*");
                server.run(
                        "clone 800 100 800 804 100 800 " + chunk + " 100 " + chunk,
                        "Successfully cloned .*");
                assertThat(data(server, chunk, chunk)).isEqualTo(written);
            }
            server.run("forceload remove all", ".*force.*");
            server.stop();
        }

        moveWorld(eris, official);
        try (Session server = new Session(official, officialCommand(official), "moved")) {
            load(server, 800, 800);
            load(server, 848, 848);
            for (int chunk : new int[] {800, 848}) {
                assertThat(data(server, chunk, chunk).values())
                        .as("official NeoForge does not keep the key when it loads a block entity")
                        .allSatisfy(keys -> assertThat(keys).isEmpty());
            }
            server.run("setblock 848 101 848 minecraft:stone", "Changed the block.*");
            server.run("forceload remove all", ".*force.*");
            List<LogEntry> moved = server.stop();
            // NeoForge reports that the world remembers the eris mod, as ParityTest documents.
            assertThat(ParityComparison.compare(officialBaseline, moved, false).newProblems())
                    .singleElement()
                    .asString()
                    .contains("The following mods have version differences that were not resolved")
                    .contains("eris (version")
                    .contains("-> MISSING)");
        }

        moveWorld(official, eris);
        try (Session server = new Session(eris, erisCommand(eris), "back")) {
            for (int chunk : new int[] {800, 848, 896}) {
                load(server, chunk, chunk);
            }
            Map<String, TreeSet<String>> readOnly = data(server, 800, 800);
            Map<String, TreeSet<String>> changed = data(server, 848, 848);
            Map<String, TreeSet<String>> untouched = data(server, 896, 896);
            System.out.println("chunk official only read: " + readOnly);
            System.out.println("chunk official changed: " + changed);
            System.out.println("chunk official never loaded: " + untouched);
            assertThat(untouched).isEqualTo(written);
            // Official NeoForge saves a chunk it loaded even when nothing changed a block in
            // it, so loading is enough to lose the data.
            assertThat(changed.values()).allSatisfy(keys -> assertThat(keys).isEmpty());
            assertThat(readOnly.values()).allSatisfy(keys -> assertThat(keys).isEmpty());
            List<LogEntry> back = server.stop();
            assertThat(ParityComparison.compare(erisBaseline, back, false).newProblems())
                    .as("new WARN/ERROR when the world comes back to Eris")
                    .isEmpty();
            assertThat(QuietLog.problems(server.lines())).as("Eris log").isEmpty();
        }
    }

    private static Map<String, String> port() throws IOException {
        return Map.of("server-port", Integer.toString(TestEnvironment.freePort()));
    }

    private static Path installPlugin(Path server) throws IOException {
        Path jar = TestEnvironment.blockDataPlugin();
        Path plugins = Files.createDirectories(server.resolve("plugins"));
        return Files.copy(jar, plugins.resolve(jar.getFileName()));
    }

    private static List<String> erisCommand(Path directory) {
        return Boots.launch(directory, LaunchMode.ERIS, "move", List.of()).command();
    }

    private static List<String> officialCommand(Path directory) {
        return Boots.launch(directory, LaunchMode.OFFICIAL, "move", List.of()).command();
    }

    /** Replaces the overworld of {@code to} with that of {@code from}; both servers are down. */
    private static void moveWorld(Path from, Path to) throws IOException {
        Path world = to.resolve("world");
        TestEnvironment.deleteRecursively(world);
        TestEnvironment.copy(from.resolve("world"), world);
    }

    /** A sign, a chest and a hopper on a platform in chunk 50 50. */
    private static void build(Session server) throws IOException, InterruptedException {
        load(server, 800, 800);
        server.run("fill 798 99 798 815 99 809 minecraft:stone", "[Ff]illed .*");
        server.run("setblock 800 100 800 minecraft:oak_sign", "Changed the block.*");
        server.run("setblock 802 100 800 minecraft:chest", "Changed the block.*");
        server.run("setblock 804 100 800 minecraft:hopper", "Changed the block.*");
    }

    private static void load(Session server, int x, int z)
            throws IOException, InterruptedException {
        server.run(
                "forceload add " + (x - 2) + " " + (z - 2) + " " + (x + 12) + " " + (z + 2),
                "force loaded|No chunks were marked.*");
        String command = "execute if loaded " + x + " 100 " + z;
        long deadline = System.nanoTime() + STEP.toNanos();
        while (server.run(command, "Test passed.*|Test failed").startsWith("Test failed")) {
            assertThat(System.nanoTime()).as("chunk %d %d loaded", x, z).isLessThan(deadline);
            Thread.sleep(100);
        }
    }

    /** The plugin keys of the sign, chest and hopper that start at {@code (x, 100, z)}. */
    private static Map<String, TreeSet<String>> data(Session server, int x, int z)
            throws IOException, InterruptedException {
        Map<String, TreeSet<String>> data = new LinkedHashMap<>();
        String[] names = {"sign", "chest", "hopper"};
        for (int i = 0; i < names.length; i++) {
            String answer =
                    server.run(
                            "data get block " + (x + 2 * i) + " 100 " + z + " PublicBukkitValues",
                            DATA_ANSWER);
            TreeSet<String> keys = new TreeSet<>();
            Matcher matcher = ENTRY.matcher(answer);
            while (matcher.find()) {
                keys.add(matcher.group(1));
            }
            assertThat(keys.isEmpty()).as(answer).isEqualTo(answer.contains(NONE));
            data.put(names[i], keys);
        }
        return data;
    }

    /** One running server, of any kind; its commands are answered in console messages. */
    private static final class Session implements AutoCloseable {
        private final ServerProcess process;

        Session(Path directory, List<String> command, String name)
                throws IOException, InterruptedException {
            process = ServerProcess.start(directory, command, name);
            try {
                process.awaitDone(Boots.READY_TIMEOUT);
            } catch (RuntimeException | InterruptedException e) {
                process.close();
                throw e;
            }
        }

        /** The match of {@code answer} in the first later message that has one. */
        String run(String command, String answer) throws IOException, InterruptedException {
            Pattern pattern = Pattern.compile(answer);
            String line =
                    process.command(
                            command,
                            raw ->
                                    ConsoleLine.message(raw)
                                            .map(message -> pattern.matcher(message).find())
                                            .orElse(false),
                            STEP);
            Matcher matcher = pattern.matcher(ConsoleLine.message(line).orElseThrow());
            matcher.find();
            return matcher.group();
        }

        List<LogEntry> stop() throws IOException, InterruptedException {
            assertThat(process.stop(Boots.STOP_TIMEOUT)).as("exit code").isZero();
            return process.entries();
        }

        List<String> lines() {
            return new ArrayList<>(process.lines());
        }

        @Override
        public void close() {
            process.close();
        }
    }
}
