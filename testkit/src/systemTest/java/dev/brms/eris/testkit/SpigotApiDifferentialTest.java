// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The Spigot layer of the API on Paper build 133 and on Eris: {@code Server.Spigot.broadcast} as
 * the client gets it, the hidden players, {@code World.Spigot}'s strikes, {@code
 * LightningStrike.Spigot} and the {@code org.spigotmc} classes of the API jar.
 */
class SpigotApiDifferentialTest {

    private static FixtureScript.ClientAction session() {
        return port -> {
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, "ErisBot");
                if (!result.joined()) {
                    return List.of("refused: " + result.disconnectReason());
                }
                List<String> rows = new ArrayList<>();
                client.play(List.of("sg: done"), Duration.ofMinutes(2), text -> null).stream()
                        .filter(text -> text.contains("sg: "))
                        .forEach(rows::add);
                return rows;
            }
        };
    }

    private static FixtureScript script() {
        FixtureScript.Builder script =
                FixtureScript.named("spigot-api")
                        .plugin(TestEnvironment.spigotDrivePlugin())
                        .awaitConsole("drive enabled", "sg: enabled")
                        .client("bot", session());
        for (String label :
                List.of(
                        "hidden=",
                        "hidden read only=",
                        "strike true:",
                        "effect true:",
                        "strike false:",
                        "effect false:",
                        "timings=",
                        "spawn location event=",
                        "done")) {
            script.awaitConsole(label, "sg: " + label + ".*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    @Test
    void theSpigotLayerAnswersAlikeOnPaperAndOnEris() throws IOException, Exception {
        Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        // Equal rows alone would also pass if nothing happened on either server.
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String text :
                    List.of(
                            "sg: broadcast one",
                            "sg: broadcast two",
                            "strike false: effect=false silent=false",
                            "effect true: effect=true silent=false",
                            "timings=ok")) {
                assertThat(rows(side))
                        .as("%s on %s", text, side.target())
                        .anyMatch(row -> row.contains(text));
            }
        }
    }
}
