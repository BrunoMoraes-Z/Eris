// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track A3: the spawn, tracking, removal and respawn events on Paper build 133 and on Eris.
 * The game causes every change (console commands, spawner blocks, the client), so the rows hold the
 * events of the watched entities in their order.
 */
class SpawnTrackDifferentialTest {

    private static final String[] LABELS = {
        "summon",
        "kill",
        "summon stand",
        "plugin remove",
        "plugin spawn",
        "merge",
        "despawn",
        "void",
        "hit",
        "pickup",
        "refused",
        "leave",
        "return",
        "spawner",
        "spawner refused",
        "trial spawner",
        "trial spawner refused",
        "summon traveller",
        "nether",
        "unload",
        "load",
        "death",
        "respawn",
    };

    static FixtureScript spawning() {
        FixtureScript.Builder script =
                FixtureScript.named("spawning")
                        .plugin(TestEnvironment.spawnDrivePlugin())
                        .awaitConsole("drive enabled", "spawn: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(8),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "spawn: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.startsWith("heard by ErisBot: <"))
                // Known difference (ADR-071, A3): with the destination loaded, build 133 reported
                // only the arrival of an entity that changes dimension; Eris also reports that it
                // left. Asserted apart below.
                .filter(text -> !text.startsWith("console: spawn: nether: "))
                .toList();
    }

    @Test
    void theSpawnAndTrackingEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(spawning());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        assertThat(result.reference().observations())
                .anyMatch(row -> row.text().contains("nether: [") && row.text().contains("added"));
        assertThat(result.eris().observations())
                .anyMatch(row ->
                        row.text()
                                .endsWith(
                                        "nether: [ARMOR_STAND untrack, ARMOR_STAND"
                                                + " removedFromWorld, ARMOR_STAND added]"));
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "PIG creatureSpawn COMMAND",
                    "PIG track",
                    "remove DEATH",
                    "remove PLUGIN",
                    "remove MERGE",
                    "remove DESPAWN",
                    "remove OUT_OF_WORLD",
                    "remove HIT",
                    "remove PICKUP",
                    "remove UNLOAD",
                    "untrack",
                    "spawnerSpawn SPAWNER",
                    "trialSpawnerSpawn TRIAL_SPAWNER",
                    "postRespawn",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
