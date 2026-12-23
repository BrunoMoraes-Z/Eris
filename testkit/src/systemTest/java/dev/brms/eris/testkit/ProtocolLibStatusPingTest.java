// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;

/**
 * With ProtocolLib installed the server still answers the server list ping and takes a join. The
 * Java newer than 21 case needs {@code -Deris.test.java=<java executable>}; on Java 21 it passes
 * without the fix of {@code NewerJavaSupport}.
 */
class ProtocolLibStatusPingTest {

    @Test
    void serverAnswersPingAndJoinWithProtocolLib() throws Exception {
        pingAndJoin("plib-ping", List.of(), dir -> {});
    }

    /** ADR-036: both automatic modes off, so only the admin list grants ProtocolLib. */
    @Test
    void serverAnswersPingAndJoinWithAGrantFromTheAdminListAlone() throws Exception {
        pingAndJoin(
                "plib-ping-lists",
                List.of("ProtocolLib"),
                dir -> {
                    try {
                        ErisTomlFixture.put(
                                dir, "plugins", "nms-auto = false", "paper-identity-auto = false");
                    } catch (IOException e) {
                        throw new UncheckedIOException(e);
                    }
                });
    }

    private static void pingAndJoin(String name, List<String> granted, Consumer<Path> prepare)
            throws Exception {
        PlibSupport.Run<List<String>> run =
                PlibSupport.runEris(
                        name,
                        List.of(TestEnvironment.protocolLibPlugin()),
                        Map.of("plugins/ProtocolLib/config.yml", PlibSupport.PLIB_CONFIG),
                        granted,
                        List.of(),
                        prepare,
                        port -> {
                            String status;
                            try (MinimalClient client =
                                    MinimalClient.connect(
                                            "127.0.0.1", port, Duration.ofSeconds(20))) {
                                status = client.status("127.0.0.1", port);
                            } catch (Exception e) {
                                status = "ping failed: " + e;
                            }
                            String join;
                            try (MinimalClient client = PlibSupport.connect(port, "PingBot")) {
                                join = client.awaitDisconnect(Duration.ofSeconds(5));
                            } catch (Exception e) {
                                join = "join failed: " + e;
                            }
                            return List.of(status, join);
                        });
        System.out.println("PLIB PING: " + run.result());
        run.log().forEach(l -> System.out.println("PLIB LOG: " + l));
        assertThat(run.result().get(0)).contains("\"version\"");
        assertThat(run.result().get(1)).isEqualTo("(still connected)");
        // Without the auto modes ProtocolLib sees no Spigot and its updater says so (ADR-036 G2).
        assertThat(PlibSupport.errors(run.log()))
                .filteredOn(line -> !line.contains("Cannot perform automatic updates"))
                .isEmpty();
        assertThat(run.exit()).isZero();
    }
}
