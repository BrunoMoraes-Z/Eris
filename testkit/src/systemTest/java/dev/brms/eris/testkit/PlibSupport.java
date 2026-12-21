// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Target;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

/**
 * Shared setup of the ProtocolLib tests of ADR-018 (T0 to T5): the same plugin set on Paper build
 * 133 and on Eris, with ProtocolLib's own switches turned off (no updater, no metrics, no network)
 * and, on Eris only, the NMS grant ProtocolLib needs ({@code [plugins] nms-plugins}).
 */
final class PlibSupport {

    /** ProtocolLib's configuration for a test server: quiet, offline, with full error detail. */
    static final String PLIB_CONFIG =
            "global:\n  auto updater:\n    notify: false\n    download: false\n  metrics: false\n"
                    + "  debug: true\n  detailed error: true\n";

    private PlibSupport() {}

    /** A script with ProtocolLib and the given extra plugins, granted on Eris. */
    static FixtureScript.Builder script(
            String name, boolean protocolLib, List<String> grantedOnEris, Path... plugins) {
        FixtureScript.Builder builder = FixtureScript.named(name);
        if (protocolLib) {
            builder.plugin(TestEnvironment.protocolLibPlugin())
                    .file("plugins/ProtocolLib/config.yml", PLIB_CONFIG);
        }
        for (Path plugin : plugins) {
            builder.plugin(plugin);
        }
        List<String> granted = new java.util.ArrayList<>(grantedOnEris);
        if (protocolLib) {
            granted.add("ProtocolLib");
        }
        return builder.prepare((target, dir) -> {
            if (target == Target.ERIS && !granted.isEmpty()) {
                ErisTomlFixture.grantNms(dir, granted.toArray(String[]::new));
            }
        });
    }

    /** A joined client and what its join saw. */
    record Joined(MinimalClient client, MinimalClient.JoinResult result) implements AutoCloseable {
        @Override
        public void close() throws IOException {
            client.close();
        }
    }

    /** Joins as {@code name}, retrying while the server finishes its start. */
    static MinimalClient connect(int port, String name) throws Exception {
        return connect(port, name, MinimalClient.Behaviour.VANILLA).client();
    }

    /** Like {@link #connect(int, String)} with the given configuration-phase behaviour. */
    static Joined connect(int port, String name, MinimalClient.Behaviour behaviour)
            throws Exception {
        IOException last = null;
        String refused = "";
        for (int attempt = 0; attempt < 20; attempt++) {
            MinimalClient client = MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20));
            try {
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, name, behaviour);
                if (result.joined()) {
                    return new Joined(client, result);
                }
                refused = result.disconnectReason() + " " + result.trace();
            } catch (IOException e) {
                last = e;
            }
            client.close();
            Thread.sleep(250);
        }
        throw last != null
                ? new IOException("could not join as " + name + "; last refusal: " + refused, last)
                : new IOException("could not join as " + name + ": " + refused);
    }

    /** The text of the observation with the given label prefix, or a marker when it is missing. */
    static String observation(Observed run, String labelPrefix) {
        return run.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> text.startsWith(labelPrefix))
                .map(text -> text.substring(labelPrefix.length()))
                .findFirst()
                .orElse("(none)");
    }

    /**
     * One Eris server run of a test that needs the whole log.
     *
     * @param result what the client scenario returned
     * @param log every server output line
     * @param exit the exit code after {@code stop}
     */
    record Run<T>(T result, List<String> log, int exit) {}

    /** What a client scenario does against the running server. */
    interface Scenario<T> {
        T run(int port) throws Exception;
    }

    /**
     * Boots Eris with the plugins, the seeded files and the NMS grant for the named plugins, runs
     * the scenario, stops the server and returns the log. {@code files} are paths below the server
     * directory.
     */
    static <T> Run<T> runEris(
            String name,
            List<Path> plugins,
            java.util.Map<String, String> files,
            List<String> granted,
            Scenario<T> scenario)
            throws Exception {
        return runEris(name, plugins, files, granted, List.of(), scenario);
    }

    /**
     * Like {@link #runEris(String, List, java.util.Map, List, Scenario)} with extra JVM arguments.
     */
    static <T> Run<T> runEris(
            String name,
            List<Path> plugins,
            java.util.Map<String, String> files,
            List<String> granted,
            List<String> jvmArgs,
            Scenario<T> scenario)
            throws Exception {
        Path dir = Boots.prepared(name, LaunchMode.ERIS, false);
        Path pluginsDir = java.nio.file.Files.createDirectories(dir.resolve("plugins"));
        for (Path jar : plugins) {
            java.nio.file.Files.copy(jar, pluginsDir.resolve(jar.getFileName()));
        }
        for (java.util.Map.Entry<String, String> file : files.entrySet()) {
            Path target = dir.resolve(file.getKey());
            java.nio.file.Files.createDirectories(target.getParent());
            java.nio.file.Files.writeString(target, file.getValue());
        }
        if (!granted.isEmpty()) {
            ErisTomlFixture.grantNms(dir, granted.toArray(String[]::new));
        }
        T result;
        int exit;
        List<String> log;
        try (ServerProcess server =
                ServerProcess.start(Boots.launch(dir, LaunchMode.ERIS, name, jvmArgs))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            result = scenario.run(TestEnvironment.PORT);
            exit = server.stop(Boots.STOP_TIMEOUT);
            log = server.lines();
        }
        return new Run<>(result, log, exit);
    }

    /**
     * What an Eris server logs at ERROR that a Paper server does not, with the known gaps named
     * here removed. G2: ProtocolLib 5.3.0 {@code Util.SPIGOT} is {@code Class.forName
     * ("org.spigotmc.SpigotConfig")}, absent on Eris, so {@code Updater.create} returns null and
     * {@code ProtocolLib.checkUpdates} throws a NullPointerException that ProtocolLib reports as
     * "INTERNAL ERROR: Cannot perform automatic updates" at its first update check (tick 20).
     */
    static final List<String> KNOWN_ERROR_MARKERS = List.of("Cannot perform automatic updates");

    /** The ERROR lines of captured server output, known gaps removed. */
    static List<String> errors(List<String> log) {
        return log.stream()
                .filter(line -> line.contains("/ERROR]"))
                .filter(line -> KNOWN_ERROR_MARKERS.stream().noneMatch(line::contains))
                .toList();
    }

    /**
     * The ERROR lines of a server's log (the file the differential run left), known gaps removed.
     */
    static List<String> errorLines(String serverName) throws IOException {
        Path root = Path.of(System.getProperty("eris.test.work"), "servers", serverName);
        Path log =
                java.nio.file.Files.isRegularFile(root.resolve("test-logs/differential.log"))
                        ? root.resolve("test-logs/differential.log")
                        : root.resolve("logs/latest.log");
        return java.nio.file.Files.readAllLines(log, java.nio.charset.StandardCharsets.UTF_8)
                .stream()
                .filter(line -> line.contains("/ERROR]"))
                .filter(line -> KNOWN_ERROR_MARKERS.stream().noneMatch(line::contains))
                .toList();
    }

    /** The lines of a server's log file that a differential run left behind. */
    static List<String> logLines(String serverName) throws IOException {
        Path root = Path.of(System.getProperty("eris.test.work"), "servers", serverName);
        Path log =
                java.nio.file.Files.isRegularFile(root.resolve("test-logs/differential.log"))
                        ? root.resolve("test-logs/differential.log")
                        : root.resolve("logs/latest.log");
        return java.nio.file.Files.readAllLines(log, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** The {@code plibprobe:} lines of a server's log that start with {@code prefix}. */
    static List<String> probeLines(String serverName, String prefix) throws IOException {
        return logLines(serverName).stream()
                .filter(line -> line.contains("plibprobe: " + prefix))
                .map(line -> line.substring(line.indexOf("plibprobe: ") + "plibprobe: ".length()))
                .toList();
    }
}
