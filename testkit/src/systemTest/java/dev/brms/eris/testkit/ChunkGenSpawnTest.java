// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * ADR-044: the animals of newly generated chunks reach no spawn handler, so one that loads a chunk
 * does not hang the server. Eris only, on a dedicated server with a short {@code max-tick-time}.
 */
class ChunkGenSpawnTest {

    private static final Duration TIMEOUT = Duration.ofMinutes(5);

    @Test
    void aSpawnHandlerThatLoadsAChunkDoesNotHangChunkGeneration() throws Exception {
        Path directory =
                TestEnvironment.newServer(
                        "chunk-gen-spawn",
                        Map.of(
                                "server-port",
                                Integer.toString(TestEnvironment.freePort()),
                                "level-seed",
                                "8675309",
                                "max-tick-time",
                                "30000"));
        TestEnvironment.warmUp(directory, LaunchMode.ERIS, TIMEOUT);
        Path plugins = Files.createDirectories(directory.resolve("plugins"));
        Path plugin = TestEnvironment.chunkDrivePlugin();
        Files.copy(plugin, plugins.resolve(plugin.getFileName()));

        ServerLaunch launch =
                new ServerLaunch(
                        directory,
                        LaunchMode.ERIS,
                        TestEnvironment.java(),
                        TestEnvironment.erisJar(),
                        TestEnvironment.baseJvmArgs(),
                        List.of(),
                        "chunkgen");
        try (ServerProcess server = ServerProcess.start(launch)) {
            server.awaitDone(TIMEOUT);
            String generated = await(server, "generated animals=");
            Matcher counts = Pattern.compile("animals=(\\d+) asked=(\\d+)").matcher(generated);
            assertThat(counts.find()).as(generated).isTrue();
            assertThat(Integer.parseInt(counts.group(1))).as("animals").isPositive();
            assertThat(Integer.parseInt(counts.group(2))).as("events for them").isZero();
            assertThat(await(server, "control asked=")).contains("asked=true spawned=true");
            assertThat(server.stop(Duration.ofMinutes(2))).isZero();
        }
    }

    private static String await(ServerProcess server, String text) throws InterruptedException {
        return server.awaitLine(0, line -> line.contains(text), TIMEOUT);
    }
}
