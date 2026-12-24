// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.Boots.Command;
import dev.brms.eris.testkit.MinimalClient.JoinResult;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;

/**
 * Access to a test pack of testkit/testpack for the opt-in system tests. The pack is never part of
 * the repository: {@code eris.test.pack} names a directory that holds two server directories built
 * by {@code :testkit:testPack}, taken from the same server-files zip, {@code official} and {@code
 * eris}, so that each launch mode owns its world (a world remembers the mods that saved it). The
 * pack's own {@code user_jvm_args.txt} is used for both modes. The tests are skipped when the
 * property is unset.
 */
final class TestPack {

    static final String PROPERTY = "eris.test.pack";
    static final int PORT = TestEnvironment.PORT;

    /** The first boot of the pack generates configs and a world: it is allowed to be slow. */
    static final Duration WARM_UP_TIMEOUT = Duration.ofMinutes(25);

    static final int WARM_UP_BOOTS = 2;

    static final Duration READY_TIMEOUT = Duration.ofMinutes(15);
    static final Duration STOP_TIMEOUT = Duration.ofMinutes(5);

    private TestPack() {}

    /**
     * The result of one measured boot.
     *
     * @param mode how the server was booted
     * @param lines every output line, answers to our own commands removed
     * @param doneIndex index of the {@code Done (} line in {@code lines}
     * @param bootTime process start to {@code Done}
     * @param idleMspt overall ms/tick samples taken shortly after boot
     * @param soakMspt overall ms/tick samples over the soak (empty when there was none)
     * @param exitCode exit code after {@code stop}
     * @param join the vanilla-protocol join attempt, or null when not attempted
     * @param answers the answers to the commands sent at the end of the run
     * @param newCrashReports names of crash reports that appeared during this run
     */
    record Run(
            LaunchMode mode,
            List<String> lines,
            int doneIndex,
            Duration bootTime,
            List<Double> idleMspt,
            List<Double> soakMspt,
            int exitCode,
            JoinResult join,
            List<String> answers,
            List<String> newCrashReports,
            List<String> debugLines) {

        /** Whether this run's FTB Ranks node list shows Twilight Forest's game-rule race. */
        boolean twilightRuleRace() {
            return FtbRanksNodes.raceEvidence(debugLines);
        }

        List<LogEntry> bootEntries() {
            return LogParser.parse(lines.subList(0, doneIndex + 1));
        }

        /** The log after {@code Done}, with the output of {@code neoforge tps} left out. */
        List<LogEntry> afterBootEntries() {
            return LogParser.parse(lines.subList(doneIndex + 1, lines.size())).stream()
                    .filter(entry -> !entry.message().contains(" TPS ("))
                    .toList();
        }
    }

    /** The directory holding the two extractions, or skips the calling test. */
    static Path root() {
        String value = System.getProperty(PROPERTY);
        Assumptions.assumeTrue(
                value != null && !value.isBlank(),
                "Set -D" + PROPERTY + " to run the test pack tests (see docs/BASELINE.md)");
        Path root = Path.of(value).toAbsolutePath().normalize();
        Assumptions.assumeTrue(Files.isDirectory(root), PROPERTY + " is not a directory: " + root);
        return root;
    }

    static Path directory(LaunchMode mode) {
        Path dir = root().resolve(mode == LaunchMode.OFFICIAL ? "official" : "eris");
        if (!Files.isDirectory(dir.resolve("mods"))) {
            throw new IllegalStateException(
                    "Build the pack with :testkit:testPack; expected "
                            + dir
                            + " (no mods/ directory there)");
        }
        // The same guard as the other system tests: never write eula=true outside local/.
        boolean local = false;
        for (Path segment : dir) {
            if (segment.toString().equals("local") || segment.toString().equals("build")) {
                local = true;
            }
        }
        if (!local) {
            throw new IllegalStateException(
                    "test pack test servers must live under a gitignored 'local' directory: "
                            + dir);
        }
        return dir;
    }

    /** The JVM arguments of the pack's {@code user_jvm_args.txt}, comments removed. */
    static List<String> packJvmArgs(Path directory) throws IOException {
        List<String> args = new ArrayList<>();
        for (String line : Files.readAllLines(directory.resolve("user_jvm_args.txt"))) {
            String trimmed = line.strip();
            if (!trimmed.isEmpty() && !trimmed.startsWith("#")) {
                args.addAll(List.of(trimmed.split("\\s+")));
            }
        }
        return args;
    }

    static ServerLaunch launch(LaunchMode mode, String name) throws IOException {
        Path dir = directory(mode);
        // Official NeoForge reads user_jvm_args.txt itself; Eris is given the same arguments.
        List<String> jvmArgs = mode == LaunchMode.OFFICIAL ? List.of() : packJvmArgs(dir);
        return new ServerLaunch(
                dir,
                mode,
                TestEnvironment.java(),
                TestEnvironment.erisJar(),
                jvmArgs,
                List.of(),
                name);
    }

    /** Installs official NeoForge with the pack's own installer, once. */
    static void installOfficial() throws IOException, InterruptedException {
        Path dir = directory(LaunchMode.OFFICIAL);
        if (Files.isDirectory(dir.resolve("libraries/net/neoforged/neoforge"))) {
            return;
        }
        Path installer;
        try (Stream<Path> files = Files.list(dir)) {
            installer =
                    files.filter(p ->
                                    p.getFileName()
                                            .toString()
                                            .matches("neoforge-.*-installer\\.jar"))
                            .findFirst()
                            .orElseThrow(
                                    () -> new IllegalStateException("No installer jar in " + dir));
        }
        Process process =
                new ProcessBuilder(
                                TestEnvironment.java().toString(),
                                "-jar",
                                installer.getFileName().toString(),
                                "--installServer",
                                ".")
                        .directory(dir.toFile())
                        .redirectErrorStream(true)
                        .redirectOutput(dir.resolve("install.log").toFile())
                        .start();
        if (!process.waitFor(20, java.util.concurrent.TimeUnit.MINUTES)) {
            process.destroyForcibly();
            throw new IllegalStateException("The NeoForge installer timed out; see install.log");
        }
        if (process.exitValue() != 0) {
            throw new IllegalStateException(
                    "The NeoForge installer failed (" + process.exitValue() + "); see install.log");
        }
    }

    /** Writes eula.txt and server.properties, identical for both modes. */
    static void configure(Path dir) throws IOException {
        Files.writeString(dir.resolve("eula.txt"), "eula=true\n");
        Files.writeString(
                dir.resolve("server.properties"),
                """
                # Generated by the Eris testkit
                online-mode=false
                server-port=%d
                level-seed=eris-test
                view-distance=6
                simulation-distance=4
                max-tick-time=-1
                spawn-protection=0
                """
                        .formatted(PORT));
    }

    /**
     * Prepares one directory and boots it twice so that first-boot output is out of the way. The
     * second boot matters: mods such as Moonlight and Sawmill generate and cache resource packs on
     * the first boot and take the cached path afterwards, which changes their log and the recipe
     * count. Every measured boot is therefore at least the third.
     */
    static void prepare(LaunchMode mode) throws IOException, InterruptedException {
        if (mode == LaunchMode.OFFICIAL) {
            installOfficial();
        }
        Path dir = directory(mode);
        // A run that was killed leaves its fixture plugins and NMS grant behind.
        PackFixtureState.restore(dir);
        configure(dir);
        for (int n = 1; n <= WARM_UP_BOOTS; n++) {
            if (Files.exists(dir.resolve("test-logs/pack-warmup-" + n + ".done"))) {
                continue;
            }
            try (ServerProcess server = ServerProcess.start(launch(mode, "pack-warmup-" + n))) {
                awaitDone(server, WARM_UP_TIMEOUT);
                int exit = server.stop(STOP_TIMEOUT);
                if (exit != 0) {
                    throw new IllegalStateException(
                            "test pack warm-up boot " + n + " exited with " + exit);
                }
                Files.writeString(dir.resolve("test-logs/pack-warmup-" + n + ".done"), "ok\n");
            }
        }
    }

    /** {@link ServerProcess#awaitDone}, naming the Twilight Forest race when it explains an OOM. */
    private static Duration awaitDone(ServerProcess server, Duration timeout)
            throws InterruptedException {
        try {
            return server.awaitDone(timeout);
        } catch (IllegalStateException e) {
            String diagnosis = TwilightRuleRace.outOfMemoryDiagnosis(server.lines()).orElse(null);
            if (diagnosis == null) {
                throw e;
            }
            throw new IllegalStateException(e.getMessage() + ". " + diagnosis, e);
        }
    }

    /** One overall ms/tick sample from {@code neoforge tps}. */
    static double sample(ServerProcess server) throws IOException, InterruptedException {
        String line = server.command("neoforge tps", TpsSample::isOverall, Duration.ofSeconds(60));
        return TpsSample.meanTickMillis(line).orElseThrow();
    }

    /**
     * Boots, samples idle MSPT, optionally joins with a vanilla-protocol client, soaks, sends the
     * commands, and stops.
     *
     * @param soak how long to keep sampling after the idle samples (zero for none)
     * @param sampleEvery the interval between soak samples
     * @param join whether to attempt a vanilla-protocol join before the soak
     */
    static Run run(
            LaunchMode mode,
            String name,
            Duration soak,
            Duration sampleEvery,
            boolean join,
            List<Command> commands)
            throws IOException, InterruptedException, java.util.zip.DataFormatException {
        Path dir = directory(mode);
        Path crashes = dir.resolve("crash-reports");
        List<String> crashesBefore = crashReports(crashes);
        try (ServerProcess server = ServerProcess.start(launch(mode, name))) {
            Duration bootTime = awaitDone(server, READY_TIMEOUT);
            System.out.println("[" + name + "] boot " + bootTime.toMillis() / 1000.0 + " s");
            Thread.sleep(Duration.ofSeconds(30).toMillis());
            List<Double> idle = new ArrayList<>();
            for (int i = 0; i < 5; i++) {
                idle.add(sample(server));
                Thread.sleep(Duration.ofSeconds(4).toMillis());
            }
            JoinResult joinResult = null;
            if (join) {
                try (MinimalClient client =
                        MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(30))) {
                    joinResult = client.join("127.0.0.1", PORT, "ErisBot");
                }
                System.out.println("[" + name + "] join: " + joinResult);
            }
            List<Double> soakSamples = new ArrayList<>();
            long end = System.nanoTime() + soak.toNanos();
            while (System.nanoTime() < end) {
                Thread.sleep(sampleEvery.toMillis());
                soakSamples.add(sample(server));
            }
            List<String> answers = new ArrayList<>();
            for (Command command : commands) {
                answers.add(
                        command.text()
                                + " -> "
                                + server.command(
                                        command.text(), command.answer(), Duration.ofSeconds(60)));
            }
            int exit = server.stop(STOP_TIMEOUT);
            List<String> lines = server.lines();
            // Tolerated by the comparisons (LogNormalizer, MODPACK), but never silently.
            long races =
                    LogParser.parse(lines).stream().filter(TwilightRuleRace::isRaceError).count();
            if (races > 0) {
                System.out.println(
                        "[" + name + "] tolerated Twilight Forest game-rule race ERROR: " + races);
            }
            int done = 0;
            while (done < lines.size()
                    && !(lines.get(done).contains(" Done (")
                            && lines.get(done).contains("! For help"))) {
                done++;
            }
            for (String answer : answers) {
                lines.remove(answer.substring(answer.indexOf(" -> ") + 4));
            }
            // The run's own debug.log: the next start rolls it into debug-N.log.gz.
            Path debugLog = dir.resolve("logs").resolve("debug.log");
            List<String> debugLines =
                    Files.isRegularFile(debugLog)
                            ? Files.readAllLines(
                                            debugLog, java.nio.charset.StandardCharsets.ISO_8859_1)
                                    .stream()
                                    .filter(l -> l.contains("[FTB Ranks/]"))
                                    .toList()
                            : List.of();
            if (FtbRanksNodes.raceEvidence(debugLines)) {
                System.out.println(
                        "["
                                + name
                                + "] tolerated Twilight Forest game-rule race: FTB Ranks listed neither "
                                + FtbRanksNodes.RACE_NAMES
                                + ", "
                                + FtbRanksNodes.RACE_NODES
                                + " added to its command-node count");
            }
            List<String> newCrashes = new ArrayList<>(crashReports(crashes));
            newCrashes.removeAll(crashesBefore);
            return new Run(
                    mode,
                    lines,
                    done,
                    bootTime,
                    idle,
                    soakSamples,
                    exit,
                    joinResult,
                    answers,
                    newCrashes,
                    debugLines);
        }
    }

    private static List<String> crashReports(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) {
            return List.of();
        }
        try (Stream<Path> files = Files.list(dir)) {
            return files.map(p -> p.getFileName().toString()).toList();
        }
    }
}
