// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-071 track E1 on the pinned Paper reference and on Eris: the {@code animaldrive} fixture
 * feeds, breeds, dyes and kills animals around one player. Every line is the same except the {@code
 * amount} ones, where Eris keeps the food Paper uses up.
 */
class AnimalDifferentialTest {

    private static final String[] LABELS = {
        "love accept",
        "love cancel",
        "breed accept",
        "breed cancel",
        "eggs accept",
        "eggs cancel",
        "wool accept",
        "wool accept again",
        "wool edit",
        "wool edit again",
        "wool cancel",
        "wool cancel again",
        "regrow accept",
        "regrow cancel",
        "pet accept collar",
        "pet accept sit",
        "pet accept death",
        "pet cancel collar",
        "pet cancel sit",
        "pet cancel death",
        "pet edit collar",
        "pet edit sit",
        "pet edit death",
        "bee cancel",
        "bee accept",
    };

    static FixtureScript animals() {
        FixtureScript.Builder script =
                FixtureScript.named("animal-events")
                        .plugin(TestEnvironment.animalDrivePlugin())
                        .awaitConsole("drive enabled", "animal: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(8),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : LABELS) {
            script.awaitConsole(label, "animal: " + label + ": events=.*");
        }
        for (String count :
                new String[] {
                    "breed accept: cows",
                    "breed cancel: cows",
                    "bee cancel: bees",
                    "bee accept: bees",
                    "wool accept: colour",
                    "wool edit: colour",
                    "wool cancel: colour"
                }) {
            script.awaitConsole(count, "animal: " + count + "=.*");
        }
        for (String amount : new String[] {"love cancel", "wool cancel"}) {
            script.awaitConsole("amount " + amount, "animal: amount " + amount + " .*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.advancement"))
                .filter(text -> !text.contains("animal: amount love cancel"))
                .toList();
    }

    @Test
    void theAnimalEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(animals());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal rows alone would also pass if nothing happened on either side.
        for (String text :
                new String[] {
                    "love COW by=ErisBot ticks=600",
                    "breed COW mother=COW father=COW breeder=ErisBot with=WHEAT xpRolled=true",
                    "spawn BREEDING COW",
                    "breed accept: cows=3",
                    "breed cancel: cows=2",
                    "fertilize TURTLE TURTLE breeder=ErisBot with=SEAGRASS",
                    "wool SHEEP BLUE was=WHITE by=ErisBot",
                    "wool accept: colour=BLUE",
                    "wool edit: colour=LIME",
                    "wool cancel: colour=WHITE",
                    "regrow SHEEP",
                    "dye WOLF BLUE by=ErisBot",
                    "sit WOLF true",
                    "petdeath WOLF",
                    "enter BEE BEEHIVE",
                    "bee cancel: bees=1",
                    "bee accept: bees=0",
                }) {
            assertThat(rows(result.eris())).as(text).anyMatch(row -> row.contains(text));
        }
        // Paper uses the wheat before it asks (the event says nothing); Eris asks first.
        assertThat(result.reference().observations())
                .anyMatch(row -> row.text().contains("amount love cancel wheat=2"));
        assertThat(result.eris().observations())
                .anyMatch(row -> row.text().contains("amount love cancel wheat=3"));
    }
}
