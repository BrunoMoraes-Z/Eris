// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.Behaviour;
import dev.brms.eris.testkit.PlibSupport.Run;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ADR-018 track N3-c, the D2 {@code NegotiationGuard}: a connection that is still in the
 * CONFIGURATION phase about 30 s after it started, while a plugin holds the NMS grant, makes one
 * WARN that names the connection, the phase and the plugins. Nothing is hidden or altered (the
 * owner ruled that out), and without a grant the guard is never armed.
 *
 * <p>A stalled negotiation is a client that takes part in the common negotiation but never answers
 * {@code c:register}: NeoForge's {@code CommonRegisterTask} waits for it, the server keeps the
 * connection (its keep-alives are answered) and the phase does not end. (A client that only skips
 * the acknowledgement of Finish Configuration is cut by the server's own 30 s read timeout, so it
 * does not make a stall.) A normal join, before and after it, must add no WARN.
 */
class NegotiationGuardTest {

    private static final String MARK = "has been in the CONFIGURATION phase";

    private static List<String> warnings(Run<?> run) {
        return run.log().stream().filter(l -> l.contains(MARK)).toList();
    }

    /** A normal join, a client that stalls for 40 s, then another normal join. */
    private static String scenario(int port) throws Exception {
        try (PlibSupport.Joined first = PlibSupport.connect(port, "GoodOne", Behaviour.COMMON)) {
            first.client().collectChat(List.of("never"), Duration.ofSeconds(2));
        }
        String stalled;
        try (MinimalClient client =
                MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
            MinimalClient.JoinResult result =
                    client.join(
                            "127.0.0.1",
                            port,
                            "StallBot",
                            Behaviour.silentOn("c:register", Duration.ofSeconds(40)));
            stalled = result.joined() + " " + result.disconnectReason();
        }
        try (PlibSupport.Joined second = PlibSupport.connect(port, "GoodTwo", Behaviour.COMMON)) {
            second.client().collectChat(List.of("never"), Duration.ofSeconds(2));
        }
        return stalled;
    }

    @Test
    void aStalledNegotiationWithAGrantedPluginWarnsOnce() throws Exception {
        Run<String> run =
                PlibSupport.runEris(
                        "guard-stalled-granted",
                        // The probe touches the Paper registry on the server thread: a bare
                        // ProtocolLib fails the first join (gap G1, ProtocolLibFirstJoinTest).
                        List.of(
                                TestEnvironment.protocolLibPlugin(),
                                TestEnvironment.plibProbePlugin()),
                        Map.of(
                                "plugins/ProtocolLib/config.yml",
                                PlibSupport.PLIB_CONFIG,
                                "plugins/PlibProbe/config.yml",
                                "mode: observe\n"),
                        List.of("ProtocolLib"),
                        NegotiationGuardTest::scenario);
        System.out.println("GUARD stalled client: " + run.result());
        warnings(run).forEach(l -> System.out.println("GUARD WARN: " + l));
        assertThat(run.result()).startsWith("false stalled");
        assertThat(warnings(run))
                .as("exactly one WARN, for the stalled connection only")
                .hasSize(1);
        String warn = warnings(run).get(0);
        assertThat(warn)
                .contains("/WARN]")
                .contains("127.0.0.1")
                .contains("CONFIGURATION")
                .contains("[ProtocolLib]")
                .contains("protocol_lib_inbound_interceptor");
        assertThat(run.exit()).isZero();
        // Nothing else new: the only ERROR-level lines allowed are none.
        assertThat(PlibSupport.errors(run.log()))
                .as("new ERROR lines (known gap G2 removed)")
                .isEmpty();
    }

    @Test
    void withoutAGrantTheGuardIsNeverArmed() throws Exception {
        Run<String> run =
                PlibSupport.runEris(
                        "guard-stalled-ungranted",
                        List.of(TestEnvironment.helloPlugin()),
                        Map.of(),
                        List.of(),
                        NegotiationGuardTest::scenario);
        assertThat(run.result()).startsWith("false stalled");
        assertThat(warnings(run)).as("no grant, no guard").isEmpty();
        assertThat(run.exit()).isZero();
    }
}
