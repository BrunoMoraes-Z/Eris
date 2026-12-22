// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import dev.brms.eris.testkit.MinimalClient.Payload;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-037 D1: the plugin side of a proxy conversation on the pinned Paper reference and on Eris.
 * The test client plays the proxy: it registers {@code bungeecord:main}, sends a message on it and
 * reads what comes back. The fixture plugin listens on {@code BungeeCord} and answers with the
 * bytes reversed. What the plugin receives (channel name and bytes), what the client receives
 * (channel and bytes) and which register events fire must match.
 */
class PluginMessagingDifferentialTest {

    private static final byte[] MESSAGE = {1, 2, 3, 4, 5};

    static List<String> proxy(int port) throws Exception {
        List<String> seen = new ArrayList<>();
        try (MinimalClient client =
                MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
            var joined = client.join("127.0.0.1", port, "ProxyBot");
            if (!joined.joined()) {
                throw new IllegalStateException("not joined: " + joined.disconnectReason());
            }
            List<Payload> atJoin =
                    MinimalClient.payloads(client.collectPackets(Duration.ofSeconds(3)));
            for (Payload payload : atJoin) {
                seen.add("at join " + payload.channel() + " " + show(payload.data()));
            }
            client.sendRegister("bungeecord:main");
            Thread.sleep(500);
            client.sendCustomPayload("bungeecord:main", MESSAGE);
            for (Payload payload :
                    MinimalClient.payloads(client.collectPackets(Duration.ofSeconds(3)))) {
                seen.add("reply " + payload.channel() + " " + show(payload.data()));
            }
        }
        return seen;
    }

    private static String show(byte[] data) {
        return HexFormat.of().formatHex(data);
    }

    @Test
    void aProxyConversationMatchesPaper() throws Exception {
        FixtureScript script =
                FixtureScript.named("pluginmessaging")
                        .plugin(TestEnvironment.msgProbePlugin())
                        .awaitConsole("enabled", "msgprobe: enabled")
                        .client("proxy", PluginMessagingDifferentialTest::proxy)
                        .awaitConsole("register event", "msgprobe: register ProxyBot \\S+")
                        .awaitConsole(
                                "plugin received",
                                "msgprobe: received \\S+ from ProxyBot 0102030405")
                        .stop()
                        .build();
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        result.requireMatch();
        assertThat(result.eris().observations().stream().map(o -> o.text()).toList())
                .anyMatch(t -> t.contains("reply bungeecord:main 0504030201"));
    }
}
