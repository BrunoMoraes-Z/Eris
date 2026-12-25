// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * ADR-053 track T2: Bukkit, keyed and Adventure boss bars on Paper build 133 and on Eris, around
 * changes, hiding, a death and a second join. Compared: the boss event packets the client gets, by
 * operation and content, and the API's answers. The Eris players are facade players.
 */
class BossBarDifferentialTest {

    /** Joins, records the boss event packets until {@code done} is heard, and leaves. */
    private static FixtureScript.ClientAction session(String done) {
        return port -> {
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20))) {
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, "ErisBot");
                if (!result.joined()) {
                    return List.of("refused: " + result.disconnectReason());
                }
                List<String> rows = new ArrayList<>();
                // The ids are random: a bar is known by the first letter of its first title.
                Map<UUID, String> labels = new HashMap<>();
                client.onBossEvent(packet -> {
                    if (packet.operation().equals("add")) {
                        labels.put(packet.bar(), packet.content().substring(6, 7));
                    }
                    rows.add(
                            labels.getOrDefault(packet.bar(), "?")
                                    + " "
                                    + packet.operation()
                                    + " "
                                    + packet.content());
                });
                List<String> chat =
                        client.play(
                                List.of(done),
                                Duration.ofMinutes(3),
                                text ->
                                        FixtureScript.RESPAWN_CUE.matcher(text).find()
                                                ? MinimalClient.Walk.pressRespawn()
                                                : null);
                rows.add("finished=" + chat.stream().anyMatch(text -> text.contains(done)));
                return rows;
            }
        };
    }

    private static FixtureScript script() {
        FixtureScript.Builder script =
                FixtureScript.named("boss-bars")
                        .plugin(TestEnvironment.bossBarDrivePlugin())
                        .prepare((target, server) -> {
                            // A grant loads the CraftBukkit facade: its CraftPlayer must
                            // forward the boss bar calls.
                            if (target == DifferentialRun.Target.ERIS) {
                                ErisTomlFixture.grantNms(server, "BossBarDrive");
                            }
                        })
                        .awaitConsole("drive enabled", "bars: enabled")
                        .client("first", session("wg: done1"))
                        .client("second", session("wg: done2"));
        for (String label :
                List.of(
                        "initial plain=",
                        "craftplayer=",
                        "shown:",
                        "read plain=",
                        "hidden:",
                        "respawn event",
                        "respawned:",
                        "respawned and hidden:",
                        "rejoined:",
                        "shown again:",
                        "hidden again:",
                        "removed=")) {
            script.awaitConsole(label, "bars: " + label + ".*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    @Test
    void bossBarsReachTheClientAlikeOnPaperAndOnEris() throws IOException, Exception {
        Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either server.
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String text :
                    List.of(
                            "first: B add",
                            "first: K add",
                            "first: A add",
                            "first: A name",
                            "first: finished=true",
                            "second: K add",
                            "second: finished=true",
                            "craftplayer=true",
                            "bars: respawn event",
                            "bars: respawned:")) {
                assertThat(rows(side))
                        .as("%s on %s", text, side.target())
                        .anyMatch(row -> row.contains(text));
            }
        }
    }
}
