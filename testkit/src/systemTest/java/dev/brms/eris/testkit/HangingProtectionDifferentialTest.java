// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-039 T4: the hanging and object-damage events against the real WorldGuard 7.0.12 and
 * GriefPrevention 16.18.5 on Paper build 133 and on Eris. The game causes everything: the client
 * places, hits and shoots, TNT explodes and the support is removed with {@code /setblock}. No
 * driver calls an event. Each case has a protected area and an unprotected control next to it.
 */
class HangingProtectionDifferentialTest {

    private static final String[] CASES = {
        "place frame",
        "place painting",
        "hit empty frame",
        "hit framed item",
        "rotate framed item",
        "hit painting",
        "shoot framed item",
        "shoot painting",
        "hit stand",
        "support removed",
        "explosion",
        "hit crystal"
    };

    private static List<String> labels() {
        List<String> labels = new ArrayList<>();
        for (String area : new String[] {"inside", "outside"}) {
            for (String name : CASES) {
                if (name.startsWith("place ")) {
                    labels.add(area + " " + name + " hand");
                }
                labels.add(area + " " + name);
            }
        }
        return labels;
    }

    /** The TNT cases of the WorldGuard scenario; the last is summoned, so nobody lights it. */
    private static final String[] TNT_CASES = {
        "tnt member own region",
        "tnt member beside border",
        "tnt stranger interact allow",
        "tnt stranger outside",
        "tnt summoned in region"
    };

    private static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("hanging-" + scenario)
                .plugin(TestEnvironment.hangingDrivePlugin())
                .file("plugins/HangingDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "hanging: enabled")
                .joinAndWalk("ErisBot", Duration.ofMinutes(12), "wg: welcome", "wg: scenario done");
    }

    private static FixtureScript script(FixtureScript.Builder script) {
        for (String label : labels()) {
            script.awaitConsole(label, "hanging: " + label + ":.*");
        }
        return script.stop().build();
    }

    static FixtureScript worldGuard() {
        FixtureScript.Builder tnt = drive("worldguard");
        for (String label : TNT_CASES) {
            if (!label.contains("summoned")) {
                tnt.awaitConsole(label + " lit", "hanging: " + label + " lit:.*");
            }
            tnt.awaitConsole(label, "hanging: " + label + ":.*");
        }
        return script(
                tnt
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN));
    }

    static FixtureScript griefPrevention() {
        return script(drive("griefprevention").plugin(TestEnvironment.griefPreventionPlugin()));
    }

    /** The WorldEdit line about its missing Bukkit adapter, which only Eris shows (ADR-012). */
    private static final String ADAPTER_NOTICE = "enginehub.org";

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.contains(ADAPTER_NOTICE))
                // The game's own echo of the harness's console commands to an operator.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .toList();
    }

    /**
     * The game reads the {@code TileX} of a summoned hanging before {@code /summon} positions it,
     * so it logs one error for each of the eight hangings of an area, on Paper too.
     */
    private static final QuietLog.Expected SUMMONED_HANGING =
            QuietLog.Expected.line(
                    "a summoned hanging", 16, "Block-attached entity at invalid position");

    private static void requireSame(Result result) throws java.io.IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of(SUMMONED_HANGING)))
                .as("quiet Eris log")
                .isEmpty();
    }

    /** Both servers show each of these rows: equal rows alone would also pass if nothing ran. */
    private static void requireOnBoth(Result result, String... texts) {
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String text : texts) {
                assertThat(rows(side))
                        .as("%s on %s", text, side.target())
                        .anyMatch(row -> row.contains(text));
            }
        }
    }

    /** What a stranger may not do in the area, and what the control shows the game does. */
    private static final String[] PROTECTED = {
        "inside place frame: frames=0 paintings=0",
        "inside place painting: frames=0 paintings=0",
        "inside hit empty frame: frames=1",
        "inside hit framed item: frames=1 paintings=0 stands=0 crystals=0 drops=[]",
        "inside hit painting: frames=0 paintings=1",
        "inside shoot painting: frames=0 paintings=1",
        "inside hit stand: frames=0 paintings=0 stands=1",
        "inside hit crystal: frames=0 paintings=0 stands=0 crystals=1",
        "outside place frame: frames=1",
        "outside place painting: frames=0 paintings=1",
        "outside hit framed item: frames=1 paintings=0 stands=0 crystals=0 drops=[diamondx1]",
        "outside hit stand: frames=0 paintings=0 stands=0",
        "outside hit crystal: frames=0 paintings=0 stands=0 crystals=0",
        "inside shoot framed item: frames=1 paintings=0 stands=0 crystals=0 drops=[]",
        "outside shoot framed item: frames=1 paintings=0 stands=0 crystals=0 drops=[diamondx1]",
        "outside support removed: frames=0",
    };

    @Test
    void worldGuardProtectsHangingsAndObjectsAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(worldGuard());

        requireSame(result);
        requireOnBoth(result, PROTECTED);
        requireOnBoth(
                result,
                "inside support removed: frames=0",
                "inside explosion: frames=1",
                "outside explosion: frames=0",
                "heard by ErisBot: turned_inside",
                "heard by ErisBot: turned_outside");
        // A lit TNT and no TNT left prove that the explosion happened.
        requireOnBoth(
                result,
                "tnt member own region lit: true",
                "tnt member beside border lit: true",
                "tnt stranger interact allow lit: true",
                "tnt stranger outside lit: true",
                "tnt member own region: unexploded=0 block=broken",
                "tnt member beside border: unexploded=0 block=broken",
                "tnt stranger interact allow: unexploded=0 block=stays",
                "tnt stranger outside: unexploded=0 block=broken",
                "tnt summoned in region: unexploded=0 block=stays");
    }

    @Test
    void griefPreventionProtectsHangingsAndObjectsAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(griefPrevention());

        requireSame(result);
        requireOnBoth(result, PROTECTED);
        // GriefPrevention refuses every explosion break of a hanging, claimed or not.
        requireOnBoth(
                result,
                "inside support removed: frames=1",
                "inside explosion: frames=1",
                "outside explosion: frames=1",
                "heard by ErisBot: unturned_inside",
                "heard by ErisBot: turned_outside");
    }
}
