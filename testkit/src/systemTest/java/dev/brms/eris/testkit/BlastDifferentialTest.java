// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track B3: the explosion prime, firework, knockback and velocity events on Paper build 133
 * and on Eris. The game causes everything (console commands, clicks of the client), so the rows
 * hold each event, its vectors and what is left in the world.
 */
class BlastDifferentialTest {

    private static final String[] LABELS = {
        "creeper allowed",
        "creeper refused",
        "creeper edited",
        "tnt allowed",
        "tnt refused",
        "tnt edited",
        "crystal allowed",
        "crystal refused",
        "crystal edited",
        "cart allowed",
        "cart refused",
        "cart edited",
        "wither allowed",
        "wither refused",
        "wither edited",
        "firework allowed",
        "firework refused",
        "knockback allowed",
        "knockback refused",
        "knockback restored",
        "knockback edited",
        "blastpush allowed",
        "blastpush refused",
        "player allowed",
        "player refused",
        "attack boat",
        "attack cow",
    };

    static FixtureScript blasts() {
        FixtureScript.Builder script =
                FixtureScript.named("blasts")
                        .plugin(TestEnvironment.blastDrivePlugin())
                        .awaitConsole("drive enabled", "blast: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(8),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "blast: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                // The game's own echo of the harness's console commands to an operator.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .toList();
    }

    @Test
    void theBlastEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(blasts());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "prime CREEPER radius=1.0",
                    "creeper refused: left=1",
                    "prime TNT radius",
                    "cause=ENTITY_ATTACK by=ZOMBIE",
                    "cause=EXPLOSION",
                    "player allowed: asked=1 first=velocity ErisBot",
                    "EntityPushedByEntityAttackEvent BOAT",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
    }
}
