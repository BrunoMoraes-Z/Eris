// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Target;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-018 T3, a question the first T3 run raised: {@code ClientboundCustomPayloadPacket} is one
 * class in the configuration and the play phase, so ProtocolLib picks the {@code PacketType} from
 * the protocol it believes the connection is in. A listener on {@code
 * Configuration.Server.CUSTOM_PAYLOAD} was given NeoForge's play-phase {@code
 * neoforge:auxiliary_light_data}. This test puts one listener on each type and sends a plugin
 * message after the join (a play payload), on Paper build 133 and on Eris, and compares which
 * listener got which id. A play listener that never fires would break plugin messaging for every
 * plugin that uses ProtocolLib.
 */
class ProtocolLibPayloadPhasesTest {

    private static FixtureScript script(String name) {
        return PlibSupport.script(name, true, List.of(), TestEnvironment.plibProbePlugin())
                .file("plugins/PlibProbe/config.yml", "mode: payload-phases\n")
                .awaitConsole("probe enabled", "plibprobe: enabled mode=payload-phases")
                .client("stay", ProtocolLibPayloadPhasesTest::stay)
                .stop()
                .build();
    }

    private static List<String> stay(int port) throws Exception {
        try (MinimalClient client =
                PlibSupport.connect(
                                port,
                                "PhaseBot",
                                MinimalClient.Behaviour.registering("plibprobe:ping"))
                        .client()) {
            client.collectPackets(Duration.ofSeconds(5));
            return List.of("stayed");
        }
    }

    private record Phases(List<String> paper, List<String> eris) {}

    private static Phases runs;

    private static synchronized Phases runs() throws Exception {
        if (runs == null) {
            DifferentialRun.run(script("plib-phases-paper"), Target.PAPER);
            DifferentialRun.run(script("plib-phases-eris"), Target.ERIS);
            List<String> paper = PlibSupport.probeLines("diff-plib-phases-paper-paper", "phase ");
            List<String> eris = PlibSupport.probeLines("diff-plib-phases-eris-eris", "phase ");
            paper.forEach(l -> System.out.println("PHASES Paper: " + l));
            eris.stream().distinct().forEach(l -> System.out.println("PHASES Eris : " + l));
            runs = new Phases(paper, eris);
        }
        return runs;
    }

    /** The reference: on Paper the plugin message reaches the play listener and only that one. */
    @Test
    void onPaperAPluginMessageReachesThePlayListenerOnly() throws Exception {
        List<String> paper = runs().paper();
        assertThat(paper).contains("phase play plibprobe:ping");
        assertThat(paper).doesNotContain("phase config plibprobe:ping");
        // The Eris side is known not to arrive: see the disabled test below.
        assertThat(runs().eris()).doesNotContain("phase config plibprobe:ping");
    }

    /**
     * Eris gap G5, not specific to ProtocolLib. The payload bridge now exists (ADR-037 M-a and
     * M-b), but a message is sent only to a client that announced the channel in {@code
     * minecraft:register}, and the testkit client does not yet. Still disabled; it is the D4
     * differential of ADR-037 and belongs to track M-c.
     */
    @org.junit.jupiter.api.Disabled(
            "ADR-037 D4: the test client must send minecraft:register for the channel first")
    @Test
    void onErisAPluginMessageReachesThePlayListener() throws Exception {
        assertThat(runs().eris()).contains("phase play plibprobe:ping");
    }

    /**
     * Eris gap G4: NeoForge's play payloads that are sent after the join ({@code
     * neoforge:auxiliary_light_data}) are given to the listener on {@code
     * Configuration.Server.CUSTOM_PAYLOAD} (45 times in one run) and not to the one on {@code
     * Play.Server.CUSTOM_PAYLOAD}. ProtocolLib picks the type of {@code
     * ClientboundCustomPayloadPacket} from the connection's protocol, and it picks the wrong one
     * for these packets. Disabled until the cause is found.
     */
    @org.junit.jupiter.api.Disabled(
            "Eris gap G4: ProtocolLib attributes NeoForge play payloads to the configuration packet type")
    @Test
    void neoForgePlayPayloadsAreGivenToThePlayListener() throws Exception {
        List<String> eris = runs().eris();
        assertThat(eris)
                .as("play payloads the configuration listener was given")
                .noneMatch(
                        l -> l.startsWith("phase config ") && l.contains("auxiliary_light_data"));
        assertThat(eris)
                .anyMatch(l -> l.startsWith("phase play ") && l.contains("auxiliary_light_data"));
    }
}
