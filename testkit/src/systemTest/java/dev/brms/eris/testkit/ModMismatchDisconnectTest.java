// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.MinimalClient.Behaviour;
import dev.brms.eris.testkit.PlibSupport.Run;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

/**
 * ADR-018 Amendment E.8 test 1 (B1): a player who joins with a mod the server lacks is told which
 * one. NeoForge sends {@code neoforge:modded_network_setup_failed} and then disconnects, both from
 * the network thread; with a plugin that holds the NMS grant both pass through the configuration
 * send queue and neither may be lost. Four runs of the same client: no grant, ProtocolLib without a
 * listener, with a synchronous {@code CUSTOM_PAYLOAD} listener, and with a synchronous listener on
 * the disconnect packet. The first three see the same trace; the fourth gets the list, the reason
 * and a closed connection.
 */
class ModMismatchDisconnectTest {

    private static final String CHANNEL = "erismissing:required";

    /**
     * What the client saw.
     *
     * @param closedAfterMillis from the disconnect packet to the end of the stream, or -1
     */
    private record Seen(
            boolean joined,
            String reason,
            List<String> failures,
            List<String> trace,
            List<String> channels,
            long closedAfterMillis) {}

    private static Seen join(int port) throws Exception {
        try (MinimalClient client =
                MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(30))) {
            MinimalClient.JoinResult result =
                    client.join("127.0.0.1", port, "MismatchBot", Behaviour.moddedWith(CHANNEL));
            return new Seen(
                    result.joined(),
                    result.disconnectReason(),
                    client.setupFailures(),
                    result.trace(),
                    result.configurationChannels(),
                    client.closedAfterMillis());
        }
    }

    private static Run<Seen> run(String name, String mode) throws Exception {
        List<Path> plugins =
                mode == null
                        ? List.of()
                        : List.of(
                                TestEnvironment.protocolLibPlugin(),
                                TestEnvironment.plibProbePlugin());
        Map<String, String> files =
                mode == null
                        ? Map.of()
                        : Map.of(
                                "plugins/ProtocolLib/config.yml",
                                PlibSupport.PLIB_CONFIG,
                                "plugins/PlibProbe/config.yml",
                                "mode: " + mode + "\n");
        Run<Seen> run =
                PlibSupport.runEris(
                        name,
                        plugins,
                        files,
                        mode == null ? List.of() : List.of("ProtocolLib"),
                        ModMismatchDisconnectTest::join);
        System.out.println("MISMATCH " + name + ": " + run.result());
        run.log().stream()
                .filter(l -> l.contains("plibprobe:") || l.contains("MismatchBot"))
                .forEach(l -> System.out.println("MISMATCH " + name + " log " + l));
        return run;
    }

    private static void toldWhatIsMissing(SoftAssertions softly, Seen seen, String run) {
        softly.assertThat(seen.joined()).as(run + ": refused").isFalse();
        softly.assertThat(seen.failures())
                .as(run + ": the list of missing mods reached the client")
                .hasSize(1)
                .allMatch(entry -> entry.startsWith(CHANNEL + ": "));
        softly.assertThat(seen.reason()).as(run + ": NeoForge's reason").contains("incompatible");
        softly.assertThat(seen.closedAfterMillis())
                .as(run + ": closed by the disconnect itself, not a timeout or the 5 s fallback")
                .isBetween(0L, 3_000L);
    }

    @Test
    void theListOfMissingModsIsDeliveredBeforeTheDisconnect() throws Exception {
        Run<Seen> noGrant = run("mismatch-nogrant", null);
        Run<Seen> noListener = run("mismatch-plib", "spigot");
        Run<Seen> payload = run("mismatch-payload", "noop-payload");
        Run<Seen> disconnect = run("mismatch-disconnect", "noop-disconnect");

        SoftAssertions softly = new SoftAssertions();
        toldWhatIsMissing(softly, noGrant.result(), "no grant");
        toldWhatIsMissing(softly, noListener.result(), "ProtocolLib, no listener");
        toldWhatIsMissing(softly, payload.result(), "synchronous CUSTOM_PAYLOAD listener");
        toldWhatIsMissing(softly, disconnect.result(), "synchronous disconnect listener");
        for (Run<Seen> other : List.of(noListener, payload)) {
            softly.assertThat(other.result().trace()).isEqualTo(noGrant.result().trace());
            softly.assertThat(other.result().channels()).isEqualTo(noGrant.result().channels());
            softly.assertThat(other.result().failures()).isEqualTo(noGrant.result().failures());
            softly.assertThat(other.result().reason()).isEqualTo(noGrant.result().reason());
        }
        softly.assertThat(
                        PlibSupport.probeLines("mismatch-disconnect-eris", "thread out disconnect"))
                .as("the disconnect listener ran, on the server thread")
                .containsExactly("thread out disconnect Server thread");
        for (Run<Seen> run : List.of(noGrant, noListener, payload, disconnect)) {
            softly.assertThat(run.exit()).isZero();
            softly.assertThat(PlibSupport.errors(run.log())).isEmpty();
        }
        softly.assertAll();
    }
}
