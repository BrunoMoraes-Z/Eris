// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** With ProtocolLib installed the server still answers the server list ping and takes a join. */
class ProtocolLibStatusPingTest {

    @Test
    void serverAnswersPingAndJoinWithProtocolLib() throws Exception {
        PlibSupport.Run<List<String>> run =
                PlibSupport.runEris(
                        "plib-ping",
                        List.of(TestEnvironment.protocolLibPlugin()),
                        Map.of("plugins/ProtocolLib/config.yml", PlibSupport.PLIB_CONFIG),
                        List.of(),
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
        assertThat(PlibSupport.errors(run.log())).isEmpty();
        assertThat(run.exit()).isZero();
    }
}
