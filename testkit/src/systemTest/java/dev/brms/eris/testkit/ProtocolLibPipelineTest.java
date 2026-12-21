// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Target;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-018 T0, the pipeline probe: the {@code nettyspike} fixture logs {@code
 * Channel#pipeline().names()} of a joining player in four setups: Eris and Paper build 133, each
 * with and without ProtocolLib 5.3.0. It asserts that
 *
 * <ol>
 *   <li>NeoForge's own handlers and their order are the same with and without ProtocolLib (the hard
 *       rule of ADR-018 decision 3, D1: a plugin adds handlers, it never moves the game's), and
 *   <li>ProtocolLib's named handlers are present, and
 *   <li>records the Paper versus Eris difference (printed, and pinned as the expected one).
 * </ol>
 *
 * Only the PLAY phase is observable from a plugin (ADR-018 Amendment A.2).
 */
class ProtocolLibPipelineTest {

    /** ProtocolLib's three handlers, as named in its sources (ADR-018 Context). */
    private static final List<String> PLIB_HANDLERS =
            List.of(
                    "protocol_lib_inbound_protocol_getter",
                    "protocol_lib_inbound_interceptor",
                    "protocol_lib_wire_packet_encoder");

    static FixtureScript script(String name, boolean protocolLib) {
        return PlibSupport.script(
                        name,
                        protocolLib,
                        List.of("NettySpike"),
                        TestEnvironment.nettySpikePlugin())
                .awaitConsole("spike enabled", "NettySpike: enabled")
                // The client stays connected while the probe runs: a closed channel has lost its
                // handlers.
                .client("stay", ProtocolLibPipelineTest::stay)
                // The probe prints the whole report on the console when the player joins.
                .awaitConsole("pipeline", "pipeline=\\[[^\\]]*\\]")
                .stop()
                .build();
    }

    private static List<String> stay(int port) throws Exception {
        try (MinimalClient client = PlibSupport.connect(port, "PipeBot")) {
            client.collectChat(List.of("never-sent"), java.time.Duration.ofSeconds(6));
            return List.of("stayed");
        }
    }

    private static List<String> names(Observed run) {
        String text = PlibSupport.observation(run, "console: pipeline=[");
        text = text.endsWith("]") ? text.substring(0, text.length() - 1) : text;
        List<String> names = new ArrayList<>();
        for (String name : text.split(",")) {
            names.add(name.strip());
        }
        return names;
    }

    @Test
    void protocolLibAddsItsHandlersAndLeavesNeoForgesAlone() throws Exception {
        Observed eris = DifferentialRun.run(script("plib-pipe-eris", false), Target.ERIS);
        Observed erisPlib = DifferentialRun.run(script("plib-pipe-eris-plib", true), Target.ERIS);
        Observed paper = DifferentialRun.run(script("plib-pipe-paper", false), Target.PAPER);
        Observed paperPlib =
                DifferentialRun.run(script("plib-pipe-paper-plib", true), Target.PAPER);

        List<String> erisNames = names(eris);
        List<String> erisPlibNames = names(erisPlib);
        List<String> paperNames = names(paper);
        List<String> paperPlibNames = names(paperPlib);
        System.out.println("T0 Eris             : " + erisNames);
        System.out.println("T0 Eris + ProtocolLib: " + erisPlibNames);
        System.out.println("T0 Paper            : " + paperNames);
        System.out.println("T0 Paper + ProtocolLib: " + paperPlibNames);

        // 1. The game's own handlers and their order are the same with and without ProtocolLib.
        List<String> withoutPlib =
                erisPlibNames.stream().filter(name -> !name.startsWith("protocol_lib")).toList();
        assertThat(withoutPlib)
                .as("NeoForge handlers and order with ProtocolLib")
                .isEqualTo(erisNames);
        assertThat(erisNames).contains("encoder", "decoder", "packet_handler");
        assertThat(erisNames)
                .as("NeoForge's own filter is still there")
                .anyMatch(n -> n.startsWith("neoforge:"));

        // 2. ProtocolLib's handlers are present, around the codec as its sources place them:
        // the protocol getter before the decoder, the interceptor after it, the wire-packet
        // encoder after the encoder.
        assertThat(erisPlibNames).containsAll(PLIB_HANDLERS);
        assertThat(erisPlibNames.indexOf("protocol_lib_inbound_protocol_getter"))
                .isLessThan(erisPlibNames.indexOf("decoder"));
        assertThat(erisPlibNames.indexOf("protocol_lib_inbound_interceptor"))
                .isGreaterThan(erisPlibNames.indexOf("decoder"));
        assertThat(erisPlibNames.indexOf("protocol_lib_wire_packet_encoder"))
                .isGreaterThan(erisPlibNames.indexOf("encoder"));

        // 3. The Paper versus Eris difference, with and without ProtocolLib. ProtocolLib places the
        // same handlers on both; what differs is only the game's own list.
        assertThat(paperPlibNames).containsAll(PLIB_HANDLERS);
        assertThat(paperPlibNames.stream().filter(n -> !n.startsWith("protocol_lib")).toList())
                .as("Paper handlers with ProtocolLib")
                .isEqualTo(paperNames);
        List<String> onlyEris = new ArrayList<>(erisNames);
        onlyEris.removeAll(paperNames);
        List<String> onlyPaper = new ArrayList<>(paperNames);
        onlyPaper.removeAll(erisNames);
        System.out.println("T0 only on Eris : " + onlyEris);
        System.out.println("T0 only on Paper: " + onlyPaper);
        assertThat(onlyEris)
                .as("handlers only Eris has (NeoForge's)")
                .allMatch(name -> name.startsWith("neoforge:") || name.startsWith("FlowControl"));
    }
}
