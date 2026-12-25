// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observation;
import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * ADR-019 Amendment A: what a plugin writes on a sign, a chest and a hopper is there after an edit
 * of the sign, a chunk unload and reload and a restart, and goes away when the block is broken or
 * replaced, as on Paper.
 */
class BlockEntityDataDifferentialTest {

    private static final String[] POSITIONS = {"800 100 800", "802 100 800", "804 100 800"};
    private static final String DATA_ANSWER =
            ".*has the following block data: .*|Found no elements matching .*";

    private static final Pattern COMPOUND = Pattern.compile("\\{([^{}]*)\\}");

    @Test
    void blockEntityDataBehavesAsOnPaper() throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named("block-entity-data")
                        .plugin(TestEnvironment.blockDataPlugin())
                        .awaitConsole("enabled", ".*blockdata: enabled.*")
                        .console("forceload add 798 798 815 809", "force loaded")
                        .consoleUntil(
                                "execute if loaded 800 100 800", "Test passed.*", "Test failed")
                        .console("fill 798 99 798 815 99 809 minecraft:stone", "filled|Filled.*")
                        .console("setblock 800 100 800 minecraft:oak_sign", "Changed the block.*")
                        .console("setblock 802 100 800 minecraft:chest", "Changed the block.*")
                        .console("setblock 804 100 800 minecraft:hopper", "Changed the block.*")
                        .console("bd write one", "blockdata: wrote one HOPPER .*")
                        .awaitConsole("sign written", "blockdata: wrote one OAK_SIGN .*")
                        .awaitConsole("chest written", "blockdata: wrote one CHEST .*");
        read(script, "written");
        script.joinAndWalk("Editor", Duration.ofMinutes(2), "blockdata: visit done")
                .awaitConsole("sign change", "blockdata: sign change .*");
        read(script, "edited");
        dataGet(script);

        // Unload for real, then load again.
        script.console("forceload remove 798 798 815 809", "force loading|force loaded")
                .consoleUntil("bd loaded gone", "blockdata: loaded gone = false", "= true")
                .console("forceload add 798 798 815 809", "force loaded")
                .consoleUntil("bd loaded back", "blockdata: loaded back = true", "= false");
        read(script, "reloaded");
        dataGet(script);

        script.restart().consoleUntil("bd loaded boot", "blockdata: loaded boot = true", "= false");
        read(script, "restarted");
        dataGet(script);

        // Broken, put back, replaced and copied by a plugin's states.
        script.console("bd cycle", "blockdata: copy original=.*");
        for (String line :
                new String[] {
                    "broken kept",
                    "restore chest",
                    "restored CHEST",
                    "replaced HOPPER",
                    "restore hopper",
                    "restored HOPPER",
                    "onto a chest",
                    "other CHEST",
                    "back to hopper",
                    "back HOPPER"
                }) {
            script.awaitConsole(line, "blockdata: " + line + ".*");
        }

        // The same block with another state keeps its block entity; clone takes the data along.
        script.console("setblock 804 100 800 minecraft:hopper[facing=north]", "Changed the block.*")
                .console(
                        "clone 800 100 800 804 100 800 810 100 800",
                        "Successfully cloned .*block.*")
                .console("data get block 810 100 800 PublicBukkitValues", DATA_ANSWER)
                .console("data get block 812 100 800 PublicBukkitValues", DATA_ANSWER)
                .console("data get block 814 100 800 PublicBukkitValues", DATA_ANSWER);
        // Broken blocks drop items without the data.
        dropped(script, "802 100 800");
        dropped(script, "800 100 800");
        // Put back, or replaced by another block and back, they are empty.
        script.console("setblock 802 100 800 minecraft:chest", "Changed the block.*")
                .console("setblock 800 100 800 minecraft:oak_sign", "Changed the block.*")
                .console("setblock 804 100 800 minecraft:stone", "Changed the block.*")
                .console("setblock 804 100 800 minecraft:hopper", "Changed the block.*");
        read(script, "rebuilt");
        dataGet(script);

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        assertThat(result.failures()).isEmpty();
        assertThat(sorted(result.eris())).containsExactlyElementsOf(sorted(result.reference()));
        // Both sides agreeing on nothing would prove nothing.
        assertThat(result.eris().observations())
                .extracting(Observation::text)
                .anyMatch(text ->
                        text.contains("restarted OAK_SIGN snapshot={")
                                && text.contains("blockdata:event=yes")
                                && text.contains("blockdata:eventlive=yes")
                                && text.contains("blockdata:live_one=yes")
                                && text.contains("blockdata:snap_one=yes"))
                .anyMatch(text -> text.contains("restarted CHEST snapshot={blockdata:live_one=yes"))
                .anyMatch(
                        text -> text.contains("restarted HOPPER snapshot={blockdata:live_one=yes"))
                .anyMatch(text -> text.contains("rebuilt CHEST snapshot={} live={}"));
        assertThat(QuietLog.ofErisRun("block-entity-data")).as("Eris log").isEmpty();
    }

    /**
     * The observations with the entries of every compound sorted: the order in which a server
     * prints the keys of a compound is that of its hash map, and carries no meaning.
     */
    static List<String> sorted(Observed observed) {
        return observed.observations().stream()
                .map(observation ->
                        COMPOUND.matcher(observation.text())
                                .replaceAll(match -> {
                                    String[] entries = match.group(1).split(", ");
                                    Arrays.sort(entries);
                                    return Matcher.quoteReplacement(
                                            "{" + String.join(", ", entries) + "}");
                                }))
                .toList();
    }

    private static void read(FixtureScript.Builder script, String label) {
        script.console("bd read " + label, "blockdata: " + label + " (OAK_SIGN) .*");
        script.awaitConsole(label + " chest", "blockdata: " + label + " CHEST .*");
        script.awaitConsole(label + " hopper", "blockdata: " + label + " HOPPER .*");
    }

    private static void dataGet(FixtureScript.Builder script) {
        for (String position : POSITIONS) {
            script.console("data get block " + position + " PublicBukkitValues", DATA_ANSWER);
        }
    }

    private static void dropped(FixtureScript.Builder script, String position) {
        String[] at = position.split(" ");
        String near = "x=" + at[0] + ",y=" + at[1] + ",z=" + at[2] + ",distance=..4";
        script.console("kill @e[type=minecraft:item," + near + "]", "Killed .*|No entity was found")
                .console("setblock " + position + " minecraft:air destroy", "Changed the block.*")
                .consoleUntil(
                        "data get entity @e[type=minecraft:item,limit=1," + near + "] Item",
                        ".*has the following entity data: .*",
                        "No entity was found");
    }
}
