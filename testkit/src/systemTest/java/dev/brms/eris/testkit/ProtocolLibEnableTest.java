// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.JoinResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-018 track N3-b: ProtocolLib 5.3.0 (black box, ADR-011 tier C) on a real dedicated server with
 * the NMS grant (ADR-009 Amendment B lifted the item-copy thread guard it hit on the first packet).
 * The test prints every log line so a failure keeps the whole trail, then asserts that the plugin
 * enabled, that a client joins and stays connected, that no {@code Asynchronous ...!} exception was
 * logged and that the server stops cleanly.
 */
class ProtocolLibEnableTest {

    private static final int PORT = TestEnvironment.PORT;

    @Test
    void protocolLibEnablesAndAClientJoins() throws Exception {
        Path dir = Boots.prepared("protocollib", LaunchMode.ERIS, false);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        Files.copy(TestEnvironment.protocolLibPlugin(), plugins.resolve("ProtocolLib.jar"));
        Files.copy(TestEnvironment.nettySpikePlugin(), plugins.resolve("nettyspike.jar"));
        // G2 (ADR-035 Amendment E): the probe in "spigot" mode reports Util.isUsingSpigot().
        Files.copy(TestEnvironment.plibProbePlugin(), plugins.resolve("plibprobe.jar"));
        Files.createDirectories(plugins.resolve("PlibProbe"));
        Files.writeString(plugins.resolve("PlibProbe").resolve("config.yml"), "mode: spigot\n");
        // ProtocolLib is granted by the compatibility database (ADR-036); NettySpike is a fixture,
        // so
        // it stays on the explicit list.
        ErisTomlFixture.grantNms(dir, "NettySpike");
        // Verbose and offline: no updater, no metrics (no network), every warning with a stack
        // trace.
        Path config = Files.createDirectories(plugins.resolve("ProtocolLib")).resolve("config.yml");
        Files.writeString(
                config,
                "global:\n  auto updater:\n    notify: false\n    download: false\n  metrics: false\n"
                        + "  debug: true\n  detailed error: true\n");

        // The game logs a failed packet handler at debug only: turn that logger on for the trail.
        Path log4j = dir.resolve("log4j-network-debug.xml");
        Files.writeString(
                log4j,
                "<Configuration status=\"WARN\"><Appenders><Console name=\"c\" target=\"SYSTEM_OUT\">"
                        + "<PatternLayout pattern=\"[%d{HH:mm:ss}] [%t/%level] [%c]: %msg%n\"/></Console></Appenders>"
                        + "<Loggers><Logger name=\"net.minecraft.network\" level=\"debug\"/>"
                        + "<Root level=\"info\"><AppenderRef ref=\"c\"/></Root></Loggers></Configuration>\n");

        List<String> log;
        int exit;
        String joinOutcome;
        String afterJoin = "(no join)";
        try (ServerProcess server =
                ServerProcess.start(
                        Boots.launch(
                                dir,
                                LaunchMode.ERIS,
                                "protocollib",
                                List.of("-Dlog4j2.configurationFile=" + log4j.toUri())))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            // G2: /protocol check needs the updater, which exists only when ProtocolLib sees
            // Spigot. The check is one real HTTP request, so the test accepts either outcome and
            // stays runnable offline: an update or up-to-date report, or a network failure report.
            // The network-independent proofs are "plibprobe: spigot=true" and the absence of any
            // NullPointerException (the failure mode when the class is missing).
            int mark = server.mark();
            server.send("protocol check");
            server.awaitLine(
                    mark,
                    l ->
                            l.contains("The updater found an update")
                                    || l.contains("up to date")
                                    || l.contains("latest version")
                                    || l.contains("Cannot perform automatic updates")
                                    || l.contains("Unable to check")
                                    || l.contains("UnknownHostException")
                                    || l.contains("ConnectException"),
                    Duration.ofSeconds(60));
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(20))) {
                String outcome;
                try {
                    JoinResult result = client.join("127.0.0.1", PORT, "PlibBot");
                    outcome = "joined=" + result.joined() + " " + result.disconnectReason();
                } catch (Exception e) {
                    outcome = "joined=false client threw " + e;
                }
                joinOutcome = outcome;
                if (outcome.startsWith("joined=true")) {
                    // ProtocolLib's injection runs on the first packets: the client must still be
                    // connected after they were exchanged.
                    afterJoin = client.awaitDisconnect(Duration.ofSeconds(8));
                }
            }
            exit = server.stop(Boots.STOP_TIMEOUT);
            log = server.lines();
        }
        System.out.println("PLIB JOIN: " + joinOutcome + " | after: " + afterJoin);
        log.forEach(l -> System.out.println("PLIB LOG: " + l));
        assertThat(log).anyMatch(l -> l.contains("Enabling ProtocolLib"));
        assertThat(log).noneMatch(l -> l.contains("Error occurred while enabling ProtocolLib"));
        assertThat(joinOutcome).startsWith("joined=true");
        assertThat(afterJoin).isEqualTo("(still connected)");
        assertThat(log).noneMatch(l -> l.contains("Asynchronous"));
        assertThat(exit).isZero();
        // G2 (ADR-035 Amendment E): ProtocolLib finds org.spigotmc.SpigotConfig, as on Paper.
        assertThat(log).anyMatch(l -> l.contains("plibprobe: spigot=true"));
        assertThat(log).noneMatch(l -> l.contains("NullPointerException"));
    }
}
