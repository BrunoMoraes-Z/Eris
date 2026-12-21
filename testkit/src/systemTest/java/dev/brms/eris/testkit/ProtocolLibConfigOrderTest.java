// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Target;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-018 T3, the origin of an ordering change: a ProtocolLib listener on the configuration {@code
 * CUSTOM_PAYLOAD} makes the client receive the first payloads after packets the server sent later
 * (the ping that NeoForge uses as a barrier). This test runs the same client against Paper build
 * 133 and Eris, each with ProtocolLib alone and with the recording listener, and records the
 * configuration packet order the client saw, so the change can be attributed to ProtocolLib itself
 * (it appears on Paper too) or to Eris (it does not).
 */
class ProtocolLibConfigOrderTest {

    private static FixtureScript script(String name, boolean listener) {
        FixtureScript.Builder builder =
                PlibSupport.script(name, true, List.of(), TestEnvironment.plibProbePlugin())
                        .file(
                                "plugins/PlibProbe/config.yml",
                                listener ? "mode: noop-payload\n" : "mode: observe\n");
        return builder.awaitConsole("probe enabled", "plibprobe: enabled mode=[a-z-]+")
                .client("order", ProtocolLibConfigOrderTest::order)
                .stop()
                .build();
    }

    private static List<String> order(int port) throws Exception {
        try (PlibSupport.Joined joined =
                PlibSupport.connect(port, "OrderBot", MinimalClient.Behaviour.VANILLA)) {
            return List.of(
                    String.join(
                            " ",
                            joined.result().trace().stream()
                                    .filter(t -> t.startsWith("config "))
                                    .map(t -> t.substring("config ".length()))
                                    .toList()));
        }
    }

    /**
     * How many packets that are not custom payloads (0x1) the client got before the first payload.
     */
    private static int packetsBeforeTheFirstPayload(String trace) {
        return List.of(trace.split(" ")).indexOf("0x1");
    }

    private static String[] traces() throws Exception {
        Observed paperPlain =
                DifferentialRun.run(script("plib-order-paper-plain", false), Target.PAPER);
        Observed paperListener =
                DifferentialRun.run(script("plib-order-paper-listener", true), Target.PAPER);
        Observed erisPlain =
                DifferentialRun.run(script("plib-order-eris-plain", false), Target.ERIS);
        Observed erisListener =
                DifferentialRun.run(script("plib-order-eris-listener", true), Target.ERIS);
        String[] traces = {
            PlibSupport.observation(paperPlain, "order: "),
            PlibSupport.observation(paperListener, "order: "),
            PlibSupport.observation(erisPlain, "order: "),
            PlibSupport.observation(erisListener, "order: ")
        };
        System.out.println("ORDER Paper plain   : " + traces[0]);
        System.out.println("ORDER Paper listener: " + traces[1]);
        System.out.println("ORDER Eris plain    : " + traces[2]);
        System.out.println("ORDER Eris listener : " + traces[3]);
        return traces;
    }

    /**
     * The facts the attribution rests on: without a listener the first payload comes first on both
     * servers, and on Paper a listener leaves it first (the brand payload is followed by packets
     * the listener does not observe, and it is not delayed behind them).
     */
    @Test
    void withoutAListenerAndOnPaperThePayloadsComeFirst() throws Exception {
        String[] traces = traces();
        assertThat(packetsBeforeTheFirstPayload(traces[0])).as("Paper plain").isEqualTo(0);
        assertThat(packetsBeforeTheFirstPayload(traces[1])).as("Paper listener").isEqualTo(0);
        assertThat(packetsBeforeTheFirstPayload(traces[2])).as("Eris plain").isEqualTo(0);
    }

    /**
     * Eris gap G3: with the recording listener on Eris the three payloads that NeoForge sends
     * before its ping ({@code minecraft:unregister}, {@code minecraft:register}, {@code
     * neoforge:network}) reach the client after the ping, the feature flags and the known packs
     * (trace {@code 0x5 0xc 0xe 0x1 0x1 0x1 ...} against {@code 0x1 0x1 0x1 0x5 ...}). The ids and
     * their order are unchanged; the interleaving is not. NeoForge uses the ping as the barrier
     * after which it expects the client's answer to the {@code neoforge:network} query, so this is
     * the stall shape of ADR-018. Disabled until the cause is found (see the T3 report).
     */
    @org.junit.jupiter.api.Disabled(
            "Eris gap G3: observed configuration payloads are delivered after later unobserved packets")
    @Test
    void aListenerKeepsThePayloadsAheadOfThePing() throws Exception {
        String[] traces = traces();
        assertThat(packetsBeforeTheFirstPayload(traces[3])).as("Eris listener").isEqualTo(0);
    }

    /**
     * Where the reordering comes from: the thread the listener is called on for each payload, and
     * the order the client sees with the listener registered as synchronous (the default) and as
     * asynchronous. Informational; the ordering assertion is the disabled test above.
     */
    @Test
    void whichThreadSendsThePayloadsAndDoesAnAsyncListenerKeepTheOrder() throws Exception {
        for (String mode : List.of("noop-payload", "noop-payload-async")) {
            String name = "plib-order-eris-" + mode;
            FixtureScript scenario =
                    PlibSupport.script(name, true, List.of(), TestEnvironment.plibProbePlugin())
                            .file("plugins/PlibProbe/config.yml", "mode: " + mode + "\n")
                            .awaitConsole("probe enabled", "plibprobe: enabled mode=[a-z-]+")
                            .client("order", ProtocolLibConfigOrderTest::order)
                            .stop()
                            .build();
            Observed run = DifferentialRun.run(scenario, Target.ERIS);
            System.out.println("ORDER " + mode + ": " + PlibSupport.observation(run, "order: "));
            List<String> threads = PlibSupport.probeLines("diff-" + name + "-eris", "thread ");
            threads.forEach(t -> System.out.println("ORDER " + mode + " " + t));
            assertThat(threads).as(mode + ": the listener ran").isNotEmpty();
        }
    }
}
