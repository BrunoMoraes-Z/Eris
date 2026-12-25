// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * Acceptance of ADR-059 decision 4 on a dedicated server with a short {@code max-tick-time}: a
 * WorldEdit edit and its undo, each holding one tick for longer than that, do not stop the server,
 * and a main thread that hangs without telling the watchdog is still taken for dead. Eris only.
 *
 * <p>The limit is not shorter because WorldEdit tells the watchdog only while it places blocks: the
 * side effects it applies when an edit is flushed (lighting and neighbours) run without a tick. At
 * 6.5 million blocks that phase alone took more than 3 seconds, and a limit of 3 seconds stops the
 * server there.
 */
class WorldEditWatchdogTest {

    private static final long LIMIT_MILLIS = 15_000;
    private static final Duration TIMEOUT = Duration.ofMinutes(10);

    @Test
    void aLongEditSurvivesAShortMaxTickTimeAndARealHangDoesNot() throws Exception {
        int port = TestEnvironment.freePort();
        Path directory =
                TestEnvironment.newServer(
                        "worldedit-watchdog",
                        Map.of(
                                "server-port",
                                Integer.toString(port),
                                "max-tick-time",
                                Long.toString(LIMIT_MILLIS)));
        TestEnvironment.warmUp(directory, LaunchMode.ERIS, TIMEOUT);
        // Until the database verdict is on (ADR-059, track D).
        ErisTomlFixture.grantNms(directory, "WorldEdit");
        Path plugins = Files.createDirectories(directory.resolve("plugins"));
        for (Path jar :
                new Path[] {TestEnvironment.worldEditPlugin(), TestEnvironment.wedrivePlugin()}) {
            Files.copy(jar, plugins.resolve(jar.getFileName()));
        }
        Path data = Files.createDirectories(plugins.resolve("WeDrive"));
        Files.writeString(data.resolve("mode"), "watchdog");

        ServerLaunch launch =
                new ServerLaunch(
                        directory,
                        LaunchMode.ERIS,
                        TestEnvironment.java(),
                        TestEnvironment.erisJar(),
                        TestEnvironment.baseJvmArgs(),
                        java.util.List.of(),
                        "watchdog");
        try (ServerProcess server = ServerProcess.start(launch)) {
            server.awaitDone(TIMEOUT);
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                editThenHang(server, client, port);
            }
        }
    }

    private static void editThenHang(ServerProcess server, MinimalClient client, int port)
            throws Exception {
        assertThat(client.join("127.0.0.1", port, "ErisBot").joined()).isTrue();
        Thread reader =
                new Thread(
                        () -> {
                            try {
                                client.pump(text -> {});
                            } catch (IOException | java.util.zip.DataFormatException end) {
                                // Closed by the test or by the dying server.
                            }
                        },
                        "testkit-client");
        reader.setDaemon(true);
        reader.start();

        long set = millis(server, "long set");
        assertThat(await(server, "we: corner=")).contains("corner=STONE");
        int afterSet = server.mark();
        long undo = millis(server, "long undo");
        assertThat(server.awaitLine(afterSet, line -> line.contains("we: corner="), TIMEOUT))
                .contains("corner=AIR");
        await(server, "we: survived");
        System.out.println("long set " + set + " ms, long undo " + undo + " ms");
        assertThat(set).as("the edit held its tick past the limit").isGreaterThan(LIMIT_MILLIS);
        assertThat(undo).as("the undo held its tick past the limit").isGreaterThan(LIMIT_MILLIS);

        await(server, "A single server tick took");
        assertThat(server.stop(Duration.ofMinutes(2))).isNotZero();
        assertThat(server.lines()).noneMatch(line -> line.contains("we: the hang ended"));
    }

    private static String await(ServerProcess server, String text) throws InterruptedException {
        return server.awaitLine(0, line -> line.contains(text), TIMEOUT);
    }

    private static long millis(ServerProcess server, String step) throws InterruptedException {
        Matcher matcher =
                Pattern.compile("millis=(\\d+)").matcher(await(server, "we: " + step + " millis="));
        assertThat(matcher.find()).isTrue();
        return Long.parseLong(matcher.group(1));
    }
}
