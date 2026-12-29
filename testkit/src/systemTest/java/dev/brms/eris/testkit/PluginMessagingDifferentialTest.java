// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import dev.brms.eris.testkit.MinimalClient.Payload;
import java.nio.charset.StandardCharsets;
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
            client.sendCustomPayload(
                    "minecraft:unregister", "bungeecord:main".getBytes(StandardCharsets.UTF_8));
            Thread.sleep(500);
            try (MinimalClient second =
                    MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                var other = second.join("127.0.0.1", port, "SeenBot");
                if (!other.joined()) {
                    throw new IllegalStateException("not joined: " + other.disconnectReason());
                }
                second.collectPackets(Duration.ofSeconds(3));
                client.collectPackets(Duration.ofSeconds(1));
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
                        .awaitConsole("unregister event", "msgprobe: unregister ProxyBot \\S+")
                        .awaitConsole(
                                "hidden",
                                "msgprobe: hide ProxyBot SeenBot canSee=false same=true/true")
                        .awaitConsole(
                                "shown",
                                "msgprobe: show ProxyBot SeenBot canSee=true same=true/true")
                        .awaitConsole("visibility", "msgprobe: visibility done")
                        .stop()
                        .build();
        Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        result.requireMatch();
        assertThat(result.eris().observations().stream().map(o -> o.text()).toList())
                .anyMatch(t -> t.contains("reply bungeecord:main 0504030201"));
    }
}
