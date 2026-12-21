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
 * The T0 access spike of ADR-018 on a real dedicated server: a plugin that holds the NMS grant
 * proves the access steps ProtocolLib 5.3.0 depends on (Unsafe and the trusted lookup, private
 * fields of {@code Connection} and {@code IdDispatchCodec}, a write to the final {@code
 * ServerConnectionListener#channels}, a class defined at run time). The test prints every step's
 * outcome first, then asserts, so a failure keeps the whole report.
 */
class NettyAccessSpikeTest {

    private static final int PORT = TestEnvironment.PORT;

    @Test
    void aGrantedPluginHasTheAccessProtocolLibNeeds() throws Exception {
        Path dir = Boots.prepared("nettyspike", LaunchMode.ERIS, false);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        Files.copy(TestEnvironment.nettySpikePlugin(), plugins.resolve("nettyspike.jar"));
        ErisTomlFixture.grantNms(dir, "NettySpike");

        List<String> chat;
        List<String> log;
        try (ServerProcess server =
                ServerProcess.start(Boots.launch(dir, LaunchMode.ERIS, "nettyspike", List.of()))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(20))) {
                JoinResult result = client.join("127.0.0.1", PORT, "SpikeBot");
                assertThat(result.joined()).as(result.disconnectReason()).isTrue();
                chat = client.collectChat(List.of("spike[NettySpike]"), Duration.ofSeconds(20));
            }
            server.stop(Boots.STOP_TIMEOUT);
            log = server.lines();
        }
        String line =
                chat.stream()
                        .filter(c -> c.contains("spike[NettySpike]"))
                        .findFirst()
                        .orElseThrow();
        System.out.println("T0 SPIKE: " + line);
        log.stream()
                .filter(l -> l.contains("NettySpike"))
                .forEach(l -> System.out.println("T0 LOG: " + l));
        assertThat(line)
                .contains("unsafe=ok")
                .contains("trusted=ok")
                .contains("channel=ok")
                .contains("byId=ok")
                .contains("channels=ok")
                .contains("defineA=ok")
                .contains("defineB=ok")
                .doesNotContain("ERR(");
    }
}
