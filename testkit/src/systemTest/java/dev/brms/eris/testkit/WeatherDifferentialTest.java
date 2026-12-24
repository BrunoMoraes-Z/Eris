// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-050 E1b: the weather and lightning events against the real WorldGuard 7.0.12 on Paper build
 * 133 and on Eris. The game causes everything: {@code /weather}, {@code /summon}, the plugin's own
 * {@code World} calls and a channeling trident thrown by the client. No driver calls an event.
 */
class WeatherDifferentialTest {

    private static final String WEATHER_REFUSED =
            "weather:\n  disable-weather: true\n  disable-thunderstorm: true\n";

    private static FixtureScript.Builder drive(String scenario) {
        return FixtureScript.named("weather-" + scenario)
                .plugin(TestEnvironment.weatherDrivePlugin())
                .plugin(TestEnvironment.worldEditPlugin())
                .plugin(TestEnvironment.worldGuardPlugin())
                .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                .file("plugins/WeatherDrive/scenario.txt", scenario)
                .awaitConsole("drive enabled", "weather: enabled")
                .joinAndWalk("ErisBot", Duration.ofMinutes(6), "wg: welcome", "wg: scenario done");
    }

    private static FixtureScript script(FixtureScript.Builder script, String... labels) {
        for (String label : labels) {
            script.awaitConsole(label, "weather: " + label + ": .*");
        }
        return script.stop().build();
    }

    private static final String[] API_LABELS = {
        "set storm on", "set thunder on", "set storm on again", "set storm off", "set thunder off",
    };

    static FixtureScript events() {
        FixtureScript.Builder script = drive("events");
        for (String label :
                new String[] {
                    "command rain",
                    "command thunder",
                    "command clear",
                    "command rain once",
                    "command rain twice",
                    "command clear again",
                }) {
            script.awaitConsole(label, "weather: " + label + ": .*");
        }
        for (String label : API_LABELS) {
            script.awaitConsole(label, "weather: " + label + ": .*");
        }
        for (String label : new String[] {"summon inside", "summon outside"}) {
            script.awaitConsole(label, "weather: " + label + ": .*");
        }
        for (String label :
                new String[] {
                    "strike inside", "strike outside", "effect inside", "effect outside"
                }) {
            script.awaitConsole(label + " returned", "weather: " + label + " returned: .*");
            script.awaitConsole(label, "weather: " + label + ": .*");
        }
        return script(script, "trident");
    }

    static FixtureScript refused() {
        FixtureScript.Builder script =
                drive("refused").file("plugins/WorldGuard/config.yml", WEATHER_REFUSED);
        for (String label : new String[] {"command rain", "command thunder", "command clear"}) {
            script.awaitConsole(label, "weather: " + label + ": .*");
        }
        return script(script, API_LABELS);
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
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
    }

    /** Both servers show each of these: equal rows alone would also pass if nothing happened. */
    private static void requireOnBoth(Result result, String... texts) {
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            for (String text : texts) {
                assertThat(rows(side))
                        .as("%s on %s", text, side.target())
                        .anyMatch(row -> row.contains(text));
            }
        }
    }

    @Test
    void theWeatherAndLightningEventsAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(events());

        requireSame(result);
        requireOnBoth(
                result,
                "command rain: storm=true thunder=false events=[rain to=true cause=COMMAND",
                "command thunder: storm=true thunder=true events=[thunder to=true cause=COMMAND",
                "command clear: storm=false thunder=false events=[rain to=false",
                "command rain twice: storm=true thunder=false events=[]",
                "set storm on: storm=true thunder=false events=[rain to=true cause=PLUGIN",
                "set thunder on: storm=true thunder=true events=[thunder to=true cause=PLUGIN",
                "set storm on again: storm=true thunder=true events=[]",
                "set storm off: storm=false thunder=true events=[rain to=false cause=PLUGIN",
                "summon inside: storm=false thunder=false events=[bolt inside cause=COMMAND"
                        + " effect=false player=- entity=- cancelled=true, bolt inside present=false]",
                "summon outside: storm=false thunder=false events=[bolt outside cause=COMMAND"
                        + " effect=false player=- entity=- cancelled=false, bolt outside present=true]",
                "strike inside returned: true valid=false effect=false",
                "strike outside returned: true valid=true effect=false",
                "effect inside returned: true valid=false effect=true",
                "effect outside returned: true valid=true effect=true",
                "bolt mob cause=TRIDENT effect=false player=ErisBot entity=PLAYER cancelled=false");
    }

    @Test
    void worldGuardRefusesTheSameWeatherOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(refused());

        requireSame(result);
        requireOnBoth(
                result,
                "command rain: storm=false thunder=false events=[rain to=true cause=COMMAND"
                        + " world=world cancelled=true]",
                "command thunder: storm=false thunder=false",
                "set storm on: storm=false thunder=false events=[rain to=true cause=PLUGIN"
                        + " world=world cancelled=true]",
                "set thunder on: storm=false thunder=false events=[thunder to=true cause=PLUGIN"
                        + " world=world cancelled=true]");
    }
}
