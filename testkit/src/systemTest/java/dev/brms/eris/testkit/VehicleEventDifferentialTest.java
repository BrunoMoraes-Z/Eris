// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-062 track V2: {@code VehicleDamageEvent} and {@code VehicleDestroyEvent} against the real
 * WorldGuard 7.0.12 and GriefPrevention 16.18.5 on Paper build 133 and on Eris. The client hits and
 * shoots and TNT explodes; no driver calls an event. Each case has a protected area, an unprotected
 * control and one where the fixture refuses the destruction only, since a protection plugin's
 * refusal of the damage hides the second event.
 */
class VehicleEventDifferentialTest {

    private static List<String> labels(boolean worldGuard) {
        List<String> labels = new ArrayList<>();
        for (String name :
                new String[] {
                    "oak_boat",
                    "chest_boat",
                    "minecart",
                    "chest_minecart",
                    "hopper_minecart",
                    "tnt_minecart",
                    "ridden oak_boat"
                }) {
            labels.add("inside stranger " + name);
            labels.add("outside " + name);
            labels.add("keep " + name);
        }
        for (String name :
                new String[] {"creative chest_boat", "shot chest_boat", "blast chest_minecart"}) {
            labels.add("keep " + name);
            labels.add("inside stranger " + name);
        }
        if (worldGuard) {
            labels.add("inside member oak_boat");
            labels.add("inside member chest_boat");
            labels.add("inside member chest_minecart");
        }
        return labels;
    }

    private static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("vehicle-" + scenario)
                .plugin(TestEnvironment.vehicleDrivePlugin())
                .file("plugins/VehicleDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "vehicle: enabled")
                .joinAndWalk("ErisBot", Duration.ofMinutes(12), "wg: welcome", "wg: scenario done");
    }

    private static FixtureScript script(FixtureScript.Builder script, boolean worldGuard) {
        for (String label : labels(worldGuard)) {
            script.awaitConsole(label, "vehicle: " + label + ":.*");
        }
        return script.stop().build();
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

    private static void requireSame(Result result) throws java.io.IOException {
        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(rows(result.eris())).containsExactlyElementsOf(rows(result.reference()));
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of()))
                .as("quiet Eris log")
                .isEmpty();
    }

    /** Both servers show each of these rows: equal rows alone would also pass if nothing ran. */
    private static void requireOnBoth(Result result, String... patterns) {
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String pattern : patterns) {
                assertThat(rows(side))
                        .as("%s on %s", pattern, side.target())
                        .anyMatch(row -> row.matches(".*" + pattern + ".*"));
            }
        }
    }

    /** A refused destroy keeps the vehicle, its contents and its rider; a control breaks. */
    private static final String[] COMMON = {
        "keep oak_boat: left=\\[oak_boat riders=0\\] drops=\\[\\] events=.*destroy.*cancelled=true",
        "keep chest_boat: left=\\[chest_boat riders=0 holds=diamondx5\\] drops=\\[\\]",
        "keep minecart: left=\\[minecart riders=0 damage=40.0\\] drops=\\[\\]",
        "keep chest_minecart: left=\\[chest_minecart riders=0 holds=diamondx5 damage=40.0\\]",
        "keep hopper_minecart: left=\\[hopper_minecart riders=0 holds=diamondx5",
        "keep tnt_minecart: left=\\[tnt_minecart",
        "keep ridden oak_boat: left=\\[oak_boat riders=1\\] drops=\\[\\]",
        "keep creative chest_boat: left=\\[chest_boat riders=0 holds=diamondx5\\] drops=\\[\\]",
        "keep shot chest_boat: left=\\[chest_boat riders=0 holds=diamondx5\\]",
        "outside chest_boat: left=\\[\\] drops=\\[.*diamondx5",
        "outside chest_minecart: left=\\[\\] drops=\\[.*diamondx5",
        "inside stranger chest_boat: left=\\[chest_boat riders=0 holds=diamondx5\\] drops=\\[\\]",
        "inside stranger chest_minecart: left=\\[chest_minecart riders=0 holds=diamondx5",
        "inside stranger ridden oak_boat: left=\\[oak_boat riders=1\\] drops=\\[\\]",
    };

    @Test
    void worldGuardProtectsVehiclesAlikeOnPaperAndOnEris() throws Exception {
        Result result =
                DifferentialRun.both(
                        script(
                                drive("worldguard")
                                        .plugin(TestEnvironment.worldEditPlugin())
                                        .plugin(TestEnvironment.worldGuardPlugin())
                                        .file(
                                                "plugins/WorldEdit/config.yml",
                                                WorldEditDifferentialTest.OPT_IN),
                                true));

        requireSame(result);
        requireOnBoth(result, COMMON);
        requireOnBoth(result, "inside member chest_boat: left=\\[\\] drops=\\[.*diamondx5");
    }

    @Test
    void griefPreventionProtectsVehiclesAlikeOnPaperAndOnEris() throws Exception {
        Result result =
                DifferentialRun.both(
                        script(
                                drive("griefprevention")
                                        .plugin(TestEnvironment.griefPreventionPlugin()),
                                false));

        requireSame(result);
        requireOnBoth(result, COMMON);
    }
}
