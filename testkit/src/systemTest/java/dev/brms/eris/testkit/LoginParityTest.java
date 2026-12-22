// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.JoinResult;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Eris without plugins is indistinguishable from official NeoForge for a client that logs in, and
 * the login and kick Mixins really applied. Both servers boot under Mixin's strict verification,
 * one client joins and leaves, and the logs are compared; on Eris {@code /eris status} must list
 * the login, kick and plugin-messaging Mixins, which only apply once a client reaches the login
 * phase.
 */
class LoginParityTest {

    private static final int PORT = TestEnvironment.PORT;

    private record Run(List<LogEntry> entries, String status) {}

    private static Run run(LaunchMode mode) throws Exception {
        Path dir = Boots.prepared("loginparity", mode, false);
        try (ServerProcess server =
                ServerProcess.start(
                        Boots.launch(dir, mode, "loginparity", MixinAuditTest.VERIFY))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            JoinResult result = null;
            for (int attempt = 0; attempt < 20 && (result == null || !result.joined()); attempt++) {
                try (MinimalClient client =
                        MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(20))) {
                    result = client.join("127.0.0.1", PORT, "ErisBot");
                } catch (java.io.IOException e) {
                    Thread.sleep(250);
                }
            }
            assertThat(result).isNotNull();
            assertThat(result.joined()).as(mode + ": " + result.disconnectReason()).isTrue();
            server.awaitLine(
                    0, line -> line.contains("ErisBot left the game"), Duration.ofSeconds(20));
            String status =
                    mode == LaunchMode.ERIS
                            ? server.command(
                                    "eris status",
                                    line -> line.contains("Eris platform | plugins active"),
                                    Duration.ofSeconds(30))
                            : "";
            assertThat(server.stop(Boots.STOP_TIMEOUT)).isZero();
            List<String> lines = server.lines();
            if (!status.isEmpty()) {
                lines.remove(status);
            }
            return new Run(LogParser.parse(lines), status);
        }
    }

    @Test
    void aLoginWithoutPluginsLogsLikeOfficialNeoForgeAndTheMixinsApplied() throws Exception {
        Run official = run(LaunchMode.OFFICIAL);
        Run eris = run(LaunchMode.ERIS);

        assertThat(eris.status())
                .contains("ServerLoginPacketListenerImplMixin -> ")
                .contains("ServerConfigurationPacketListenerImplMixin -> ")
                .contains("ServerCommonPacketListenerImplMixin -> ")
                .contains("ServerCommonPacketListenerImplPayloadMixin -> ")
                .contains(
                        "CustomPayloadCodecMixin ->"
                                + " net.minecraft.network.protocol.common.custom.CustomPacketPayload$1")
                .contains("ServerGamePacketListenerImplMixin -> ");
        assertThat(
                        eris.entries().stream()
                                .filter(LogEntry::isWarnOrWorse)
                                .filter(MixinAuditTest::mentionsMixin)
                                .map(LogNormalizer::key))
                .as("Mixin warnings or errors")
                .isEmpty();
        ParityComparison comparison =
                ParityComparison.compare(official.entries(), eris.entries(), true);
        assertThat(comparison.newProblems()).as("new WARN/ERROR with a login").isEmpty();
        // The "logged in" line carries the client's ephemeral port, so it never normalises equal.
        assertThat(
                        comparison.extra().stream()
                                .filter(line -> !line.contains("logged in with entity id"))
                                .toList())
                .as("extra log lines with a login")
                .isEmpty();
    }
}
