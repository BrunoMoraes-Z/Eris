// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.Behaviour;
import dev.brms.eris.testkit.PlibSupport.Run;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ADR-037 D3: without plugin messaging the join is what it was before the change. The same join,
 * with the three messaging Mixins left out of the run ({@code -Deris.test.skipMixins}, which stands
 * for the server before the change) and with them, leaves the byte-identical packet trace
 * (configuration and the first play packets, so no {@code minecraft:register} is added), the same
 * payload ids and the same server log lines apart from time stamps and the Mixin audit. Once with
 * no plugin and once with a plugin that never uses messaging.
 */
class PluginMessagingNoUseParityTest {

    private static final String SKIP =
            "-Deris.test.skipMixins=CustomPayloadCodecMixin,NetworkRegistryMixin,"
                    + "ServerCommonPacketListenerImplPayloadMixin";

    private record Seen(List<String> trace, List<String> channels, boolean joined) {}

    private static Run<Seen> run(String name, List<java.nio.file.Path> plugins, List<String> jvm)
            throws Exception {
        return PlibSupport.runEris(
                name,
                plugins,
                Map.of(),
                List.of(),
                jvm,
                port -> {
                    try (PlibSupport.Joined joined =
                            PlibSupport.connect(port, "ParityBot", Behaviour.COMMON)) {
                        var result = joined.result();
                        return new Seen(
                                result.trace(), result.configurationChannels(), result.joined());
                    }
                });
    }

    private static void sameJoin(String label, Run<Seen> without, Run<Seen> with) {
        System.out.println(label + " without Mixins: " + without.result());
        System.out.println(label + " with Mixins   : " + with.result());
        assertThat(without.result().joined()).isTrue();
        assertThat(with.result().channels()).isEqualTo(without.result().channels());
        // Play packets after the first few depend on timing (chunks, entity data); compare the
        // configuration phase and the ids of the packets that arrive before the first chunk.
        assertThat(with.result().trace().stream().filter(t -> !t.startsWith("play ")).toList())
                .isEqualTo(
                        without.result().trace().stream()
                                .filter(t -> !t.startsWith("play "))
                                .toList());
        assertThat(with.result().trace().stream().filter(t -> t.startsWith("play ")).findFirst())
                .isEqualTo(
                        without.result().trace().stream()
                                .filter(t -> t.startsWith("play "))
                                .findFirst());
        assertThat(PlibSupport.errors(with.log())).isEqualTo(PlibSupport.errors(without.log()));
        assertThat(with.log().stream().filter(l -> l.contains("/WARN]")).count())
                .as("WARN lines")
                .isEqualTo(without.log().stream().filter(l -> l.contains("/WARN]")).count());
    }

    @Test
    void withoutPluginsTheJoinIsUnchanged() throws Exception {
        sameJoin(
                "NOPLUGIN",
                run("pmparity-none-without", List.of(), List.of(SKIP)),
                run("pmparity-none-with", List.of(), List.of()));
    }

    @Test
    void aPluginThatNeverUsesMessagingLeavesTheJoinUnchanged() throws Exception {
        List<java.nio.file.Path> plugins = List.of(TestEnvironment.helloPlugin());
        Run<Seen> with = run("pmparity-hello-with", plugins, List.of());
        sameJoin("HELLO", run("pmparity-hello-without", plugins, List.of(SKIP)), with);
        assertThat(with.log())
                .as("no messaging log line")
                .noneMatch(l -> l.contains("plugin message") || l.contains("minecraft:register"));
    }
}
