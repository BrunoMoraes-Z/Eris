// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-018 T5 and ADR-009: a ProtocolLib listener on an inbound packet runs on a Netty thread and
 * asks for a chunk there ({@code World#getChunkAt}). The test asserts that the call returns (an
 * answer or an exception, never a hang), that the server keeps answering after it, and compares the
 * outcome with Paper build 133.
 */
class ProtocolLibThreadingTest {

    static final FixtureScript SCRIPT =
            PlibSupport.script("plib-t5-chunk", true, List.of(), TestEnvironment.plibProbePlugin())
                    .file("plugins/PlibProbe/config.yml", "mode: chunk\n")
                    .awaitConsole("probe enabled", "plibprobe: enabled mode=chunk")
                    .client("client", ProtocolLibThreadingTest::client)
                    .awaitConsole("listener outcome", "plibprobe: chunk primary=\\w+ outcome=.*")
                    .console("list", "There are \\d+ of a max of \\d+ players online")
                    .stop()
                    .build();

    private static List<String> client(int port) throws Exception {
        try (MinimalClient client = PlibSupport.connect(port, "ChunkBot")) {
            client.sendChatCommand("plibchunk");
            // The connection must stay usable while the listener runs.
            client.collectPackets(Duration.ofSeconds(4));
            return List.of("sent");
        }
    }

    @Test
    void anOffThreadChunkLookupInAListenerDoesNotDeadlock() throws Exception {
        Result result = DifferentialRun.both(SCRIPT);
        System.out.println(result.markdown());
        // A hang shows as a missing observation (the answer never came within the step timeout).
        assertThat(result.failures()).isEmpty();
        for (DifferentialRun.Observed run : List.of(result.reference(), result.eris())) {
            assertThat(PlibSupport.observation(run, "console: plibprobe: chunk primary="))
                    .as(run.target() + ": the listener ran off the server thread")
                    .startsWith("false outcome=");
            System.out.println(run.target() + " T5 " + run.observations());
        }
        assertThat(result.differences()).as("Paper versus Eris").isEmpty();
    }
}
