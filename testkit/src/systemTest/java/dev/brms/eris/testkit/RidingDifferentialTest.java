// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-062 tracks V3 to V5 and ADR-030 slice 2: the mount and dismount events against the real
 * WorldGuard 7.0.12 on Paper build 133 and on Eris. The client right clicks boats and minecarts,
 * the pig and the armor stand take the player by a plugin call, and sneaking gets off; no driver
 * calls an event. The fixture itself refuses one entry, one exit and one take of a lectern's book,
 * the V5 case.
 */
class RidingDifferentialTest {

    /** The WorldEdit line about its missing Bukkit adapter, which only Eris shows (ADR-012). */
    private static final String ADAPTER_NOTICE = "enginehub.org";

    /**
     * A known difference: Paper refuses a stranger's right click on the lectern when the screen
     * opens, since its menu is a lectern inventory with the block as holder. Eris gives Bukkit a
     * chest view for it, so WorldGuard only refuses the take that follows. The book stays on both.
     */
    private static boolean lecternOpening(String row) {
        return row.startsWith("heard by ErisBot: Hey! Sorry, but you can't use that here.")
                || row.startsWith("heard by ErisBot: Hey! Sorry, but you can't take that here.")
                || row.startsWith("console: ride: lectern inside stranger: book");
    }

    private static List<String> labels() {
        List<String> labels = new ArrayList<>();
        List<String> cases = new ArrayList<>();
        for (String type : new String[] {"boat", "minecart", "pig", "armor_stand"}) {
            cases.add("outside " + type);
            cases.add("inside stranger " + type);
        }
        cases.add("keep-enter boat");
        cases.add("keep-exit boat");
        cases.add("keep-exit armor_stand");
        for (String name : cases) {
            labels.add(name + " mounted");
            labels.add(name + " sneaked");
        }
        labels.add("calls minecart added");
        labels.add("calls minecart refused");
        labels.add("calls minecart left");
        for (String name :
                new String[] {"lectern outside", "lectern keep", "lectern inside stranger"}) {
            labels.add(name + ": book");
        }
        labels.add("entry cart: outside");
        labels.add("entry boat: outside");
        return labels;
    }

    private static FixtureScript script() {
        FixtureScript.Builder script =
                FixtureScript.named("riding-worldguard")
                        .plugin(TestEnvironment.rideDrivePlugin())
                        .plugin(TestEnvironment.worldEditPlugin())
                        .plugin(TestEnvironment.worldGuardPlugin())
                        .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                        .awaitConsole("drive enabled", "ride: enabled")
                        .joinAndWalk(
                                "ErisBot",
                                Duration.ofMinutes(10),
                                "wg: welcome",
                                "wg: scenario done");
        for (String label : labels()) {
            script.awaitConsole(
                    label,
                    label.startsWith("lectern") || label.startsWith("entry")
                            ? "ride: " + label + "=.*"
                            : "ride: " + label + ":.*");
        }
        return script.stop().build();
    }

    private static List<String> rows(DifferentialRun.Observed side) {
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.contains(ADAPTER_NOTICE))
                // The game's own echo of the harness's console commands to an operator.
                .filter(text -> !text.startsWith("heard by ErisBot: <chat.type.admin"))
                .toList();
    }

    @Test
    void mountingAndGettingOffMatchPaper() throws Exception {
        Result result = DifferentialRun.both(script());
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris()).stream().filter(row -> !lecternOpening(row)).toList())
                .containsExactlyElementsOf(
                        rows(result.reference()).stream()
                                .filter(row -> !lecternOpening(row))
                                .toList());
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of()))
                .as("quiet Eris log")
                .isEmpty();
        // Equal rows alone would also pass if nothing ran.
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String pattern :
                    new String[] {
                        "outside boat mounted: riding=boat passengers=1 events=\\[enter boat by player"
                                + " cancelled=false.*mount boat by player.*",
                        "outside boat sneaked: riding=none passengers=0 events=\\[exit boat.*dismount.*",
                        "keep-enter boat mounted: riding=none passengers=0 events=\\[enter boat.*cancelled=true riding=none\\]",
                        "keep-exit boat sneaked: riding=boat passengers=1.*",
                        "calls minecart refused: riding=minecart passengers=1.*",
                        "calls minecart left: riding=none passengers=0.*",
                        "lectern inside stranger: book=false .*has_book=true.*",
                        "entry cart: outside=false vehicleOutside=true moved=true playerMoved=false",
                        "entry boat: outside=true vehicleOutside=true moved=true playerMoved=true",
                        "lectern outside: book=true .*events=\\[book writable_book.*cancelled=false\\]",
                        "lectern keep: book=false .*has_book=true.*cancelled=true\\]"
                    }) {
                assertThat(rows(side))
                        .as("%s on %s", pattern, side.target())
                        .anyMatch(row -> row.matches(".*" + pattern + ".*"));
            }
        }
    }
}
