// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.Behaviour;
import dev.brms.eris.testkit.PlibSupport.Run;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ADR-018 Amendment C.2 rule 1: with no plugin holding the NMS grant the configuration send queue
 * ({@code ConfigSendOrderMixin} and {@code ConfigDisconnectPendingMixin}) does nothing. The same
 * join, with the Mixins left out of the run ({@code -Deris.test.skipMixins}, which stands for the
 * server before the change) and with it, must leave the byte-identical configuration trace and
 * payload ids, and the same server log lines apart from time stamps and the Mixin audit.
 */
class ConfigSendOrderNoGrantTest {

    private record Seen(List<String> trace, List<String> channels, boolean joined) {}

    private static Run<Seen> run(String name, List<String> jvmArgs) throws Exception {
        return PlibSupport.runEris(
                name,
                List.of(),
                Map.of(),
                List.of(),
                jvmArgs,
                port -> {
                    try (PlibSupport.Joined joined =
                            PlibSupport.connect(port, "NoGrantBot", Behaviour.COMMON)) {
                        var result = joined.result();
                        return new Seen(
                                result.trace().stream()
                                        .filter(t -> !t.startsWith("play "))
                                        .toList(),
                                result.configurationChannels(),
                                result.joined());
                    }
                });
    }

    @Test
    void withoutAGrantTheConfigurationTraceIsUnchanged() throws Exception {
        Run<Seen> without =
                run(
                        "cfgsend-nogrant-without",
                        List.of(
                                "-Deris.test.skipMixins=ConfigSendOrderMixin,"
                                        + "ConfigDisconnectPendingMixin"));
        Run<Seen> with = run("cfgsend-nogrant-with", List.of());
        System.out.println("NOGRANT without Mixin: " + without.result());
        System.out.println("NOGRANT with Mixin   : " + with.result());
        assertThat(without.result().joined()).isTrue();
        assertThat(without.result().channels()).contains("c:version", "c:register");
        assertThat(with.result()).isEqualTo(without.result());
        assertThat(with.log())
                .as("no new WARN or ERROR line")
                .noneMatch(l -> l.contains("deferred configuration packet"));
        assertThat(PlibSupport.errors(with.log())).isEqualTo(PlibSupport.errors(without.log()));
    }
}
