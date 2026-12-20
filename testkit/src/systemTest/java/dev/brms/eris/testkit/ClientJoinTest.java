// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.JoinResult;
import java.nio.file.Path;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/**
 * A client without Eris (the minimal client behaves like a vanilla one) must be able to join an
 * Eris server exactly as it joins official NeoForge. Official NeoForge is the control: if it
 * refuses the client, the test is wrong, not Eris.
 */
class ClientJoinTest {

    private static final int PORT = TestEnvironment.PORT;

    /**
     * The status of the server, retried for a few seconds. {@code MinecraftServer#runServer} builds
     * the status after {@code initServer} returns, i.e. after the {@code Done} line, so a ping that
     * lands in that gap gets a closed connection (the status is still null). The window exists on
     * official NeoForge too (checked in the bytecode: {@code initServer} is followed by {@code
     * buildServerStatus}) and is tens of milliseconds wide, so the test waits for it instead of
     * racing it.
     */
    private static String statusWhenReady() throws Exception {
        java.io.IOException last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(20))) {
                return client.status("127.0.0.1", PORT);
            } catch (java.io.IOException e) {
                if (last != null) {
                    e.addSuppressed(last);
                }
                last = e;
                Thread.sleep(250);
            }
        }
        throw last;
    }

    private static String joinAndStop(Path dir, LaunchMode mode, String name) throws Exception {
        try (ServerProcess server =
                ServerProcess.start(Boots.launch(dir, mode, name, java.util.List.of()))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            String status;
            JoinResult result;
            status = statusWhenReady();
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(20))) {
                result = client.join("127.0.0.1", PORT, "ErisBot");
            }
            assertThat(result.joined())
                    .as(mode + " join: " + result.disconnectReason() + " " + result.trace())
                    .isTrue();
            server.awaitLine(
                    0, line -> line.contains("ErisBot joined the game"), Duration.ofSeconds(20));
            assertThat(server.stop(Boots.STOP_TIMEOUT)).isZero();
            System.out.println("[" + mode + "] status: " + status);
            System.out.println(
                    "["
                            + mode
                            + "] join trace: "
                            + result.trace()
                            + " channels "
                            + result.configurationChannels());
            return status;
        }
    }

    @Test
    void aClientWithoutErisJoinsLikeItJoinsOfficialNeoForge() throws Exception {
        String official =
                joinAndStop(
                        Boots.prepared("join", LaunchMode.OFFICIAL, false),
                        LaunchMode.OFFICIAL,
                        "join-official");
        String eris =
                joinAndStop(
                        Boots.prepared("join", LaunchMode.ERIS, false),
                        LaunchMode.ERIS,
                        "join-eris");

        assertThat(official).contains("\"protocol\":" + MinimalClient.PROTOCOL);
        assertThat(eris).contains("\"protocol\":" + MinimalClient.PROTOCOL);
        // The status must not advertise anything that makes a client without Eris look
        // incompatible: no Eris channel and no Eris mod entry.
        assertThat(eris.toLowerCase(java.util.Locale.ROOT)).doesNotContain("eris");
    }
}
