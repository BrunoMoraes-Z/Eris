// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

/**
 * What a plugin does to the stack an interact or place event hands out, and what stacks of more
 * than 99 do to a saved player, on Paper build 133 and on Eris with the same fixture jar (ADR-049).
 * Each case has the exact line of each server; where they differ, the difference is named.
 */
class HeldItemDifferentialTest {

    /** The line of each case on Paper, then on Eris where it differs. */
    private static Map<String, String> expected(DifferentialRun.Target target) {
        Map<String, String> lines = new LinkedHashMap<>();
        boolean paper = target == DifferentialRun.Target.PAPER;
        // Where the two differ: a placement whose stack was retyped is refused on Eris, and a
        // player's inventory keeps at most 99, so that the player can be saved (Paper keeps the
        // count and then saves nothing of the player).
        lines.put("air/take-one", "item=PAPERx5 then=PAPERx4 inventory={0:PAPERx4} block=AIR");
        lines.put("block/take-one", "item=PAPERx5 then=PAPERx4 inventory={0:PAPERx4} block=AIR");
        lines.put("left/take-one", "item=PAPERx5 then=PAPERx4 inventory={0:PAPERx4} block=AIR");
        lines.put("offhand/take-one", "item=PAPERx5 then=PAPERx4 inventory={40:PAPERx4} block=AIR");
        lines.put("air/take-last", "item=PAPERx1 then=AIRx0 inventory={} block=AIR");
        lines.put("air/type", "item=SNOWBALLx5 then=PAPERx5 inventory={0:PAPERx5} block=AIR");
        lines.put("block/take-last", "item=PAPERx1 then=AIRx0 inventory={} block=AIR");
        lines.put(
                "block/zero-and-back", "item=PAPERx5 then=PAPERx3 inventory={0:PAPERx3} block=AIR");
        lines.put(
                "block/meta",
                "item=PAPERx5 then=PAPERx5\"Used\" inventory={0:PAPERx5\"Used\"} " + "block=AIR");
        lines.put("block/type", "item=PAPERx5 then=STICKx5 inventory={0:STICKx5} block=AIR");
        lines.put("block/type-air", "item=PAPERx5 then=AIRx0 inventory={0:PAPERx5} block=AIR");
        lines.put("block/replaced", "item=PAPERx5 then=PAPERx1 inventory={0:STICKx2} block=AIR");
        lines.put("block/empty-hand", "item=null then=null inventory={} block=AIR");
        lines.put(
                "planks/take-one",
                "item=OAK_PLANKSx5 then=OAK_PLANKSx4 inventory={0:OAK_PLANKSx3} "
                        + "block=OAK_PLANKS");
        lines.put(
                "planks/take-three",
                "item=OAK_PLANKSx5 then=OAK_PLANKSx2 inventory={0:OAK_PLANKSx1} "
                        + "block=OAK_PLANKS");
        lines.put("planks/take-all", "item=OAK_PLANKSx5 then=AIRx0 inventory={} block=AIR");
        lines.put(
                "planks/cancel-take-one",
                "item=OAK_PLANKSx5 then=OAK_PLANKSx4 inventory={0:OAK_PLANKSx4} " + "block=AIR");
        lines.put("planks/type", "item=OAK_PLANKSx5 then=DIRTx5 inventory={0:DIRTx4} block=DIRT");
        lines.put("planks/left-take-all", "item=OAK_PLANKSx5 then=AIRx0 inventory={} block=AIR");
        lines.put(
                "place/take-one",
                "item=OAK_PLANKSx5 then=OAK_PLANKSx4 inventory={0:OAK_PLANKSx4} "
                        + "block=OAK_PLANKS");
        lines.put(
                "place/take-three",
                "item=OAK_PLANKSx5 then=OAK_PLANKSx2 inventory={0:OAK_PLANKSx2} "
                        + "block=OAK_PLANKS");
        lines.put("place/take-all", "item=OAK_PLANKSx5 then=AIRx0 inventory={} block=OAK_PLANKS");
        lines.put(
                "place/cancel-take-one",
                "item=OAK_PLANKSx5 then=OAK_PLANKSx4 inventory={0:OAK_PLANKSx4} " + "block=AIR");
        lines.put("place/cancel-take-last", "item=OAK_PLANKSx1 then=AIRx0 inventory={} block=AIR");
        lines.put(
                "place/hand-take-three",
                "item=OAK_PLANKSx5 then=OAK_PLANKSx2 inventory={0:OAK_PLANKSx2} "
                        + "block=OAK_PLANKS");
        lines.put(
                "place/meta",
                "item=OAK_PLANKSx5 then=OAK_PLANKSx5\"Used\" "
                        + "inventory={0:OAK_PLANKSx5\"Used\"} block=OAK_PLANKS");
        lines.put(
                "place/type",
                paper
                        ? "item=OAK_PLANKSx5 then=DIRTx5 inventory={0:DIRTx4} block=OAK_PLANKS"
                        : "item=OAK_PLANKSx5 then=DIRTx5 inventory={0:DIRTx5} block=AIR");
        lines.put(
                "place/offhand-take-three",
                "item=OAK_PLANKSx5 then=OAK_PLANKSx2 inventory={40:OAK_PLANKSx2} "
                        + "block=OAK_PLANKS");
        lines.put(
                "place/last-refill",
                "item=OAK_PLANKSx1 then=OAK_PLANKSx4 inventory={0:OAK_PLANKSx4} "
                        + "block=OAK_PLANKS");
        lines.put(
                "oversize/set",
                paper
                        ? "{0:DIAMONDx127 1:IRON_INGOTx16 2:ENDER_PEARLx100 3:DIRTx99 "
                                + "4:EMERALDx150 5:COALx99 6:COALx31 9:STONEx1 10:GLASSx105 "
                                + "20:REDSTONEx140 38:IRON_CHESTPLATEx110 39:IRON_HELMETx120 "
                                + "40:GOLD_INGOTx200}"
                        : "{0:DIAMONDx99 1:IRON_INGOTx16 2:ENDER_PEARLx99 3:DIRTx99 4:EMERALDx99 "
                                + "5:COALx99 6:COALx31 9:STONEx1 10:GLASSx99 20:REDSTONEx99 "
                                + "38:IRON_CHESTPLATEx99 39:IRON_HELMETx99 40:GOLD_INGOTx99}");
        lines.put("oversize/set-ender", "{0:DIAMONDx64 1:IRON_INGOTx16}");
        lines.put(
                "oversize/reloaded",
                paper
                        ? "{}"
                        : "{0:DIAMONDx99 1:IRON_INGOTx16 2:ENDER_PEARLx99 3:DIRTx99 4:EMERALDx99 "
                                + "5:COALx99 6:COALx31 9:STONEx1 10:GLASSx99 20:REDSTONEx99 "
                                + "38:IRON_CHESTPLATEx99 39:IRON_HELMETx99 40:GOLD_INGOTx99}");
        lines.put("oversize/reloaded-ender", paper ? "{}" : "{0:DIAMONDx64 1:IRON_INGOTx16}");
        return lines;
    }

    private static final String RELOADED = "oversize/reloaded";

    private static void awaitCases(FixtureScript.Builder script, Predicate<String> wanted) {
        for (String id : expected(DifferentialRun.Target.ERIS).keySet()) {
            if (wanted.test(id)) {
                script.awaitConsole(id, "held: " + Pattern.quote(id) + ": .*");
            }
        }
    }

    private static FixtureScript script() {
        FixtureScript.Builder script =
                FixtureScript.named("held-items")
                        .plugin(TestEnvironment.heldDrivePlugin())
                        .awaitConsole("drive enabled", "held: enabled")
                        .joinAndWalk("ErisBot", Duration.ofMinutes(5), "wg: welcome", "wg: leave");
        awaitCases(script, id -> !id.startsWith(RELOADED));
        script.restart()
                .joinAndWalk("ErisBot", Duration.ofMinutes(2), "wg: welcome", "wg: scenario done");
        awaitCases(script, id -> id.startsWith(RELOADED));
        return script.stop().build();
    }

    private static void require(SoftAssertions soft, DifferentialRun.Observed side) {
        List<String> texts =
                side.observations().stream().map(DifferentialRun.Observation::text).toList();
        expected(side.target())
                .forEach((id, line) -> {
                    String seen =
                            texts.stream()
                                    .filter(t -> t.startsWith("console: held: " + id + ": "))
                                    .findFirst()
                                    .orElse("(missing)");
                    soft.assertThat(seen)
                            .as("%s on %s", id, side.target())
                            .isEqualTo("console: held: " + id + ": " + line);
                });
    }

    @Test
    void theStacksOfEventsAndStacksAboveNinetyNine() throws Exception {
        DifferentialRun.Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        SoftAssertions soft = new SoftAssertions();
        require(soft, result.reference());
        require(soft, result.eris());
        soft.assertThat(result.failures()).isEmpty();
        soft.assertAll();
    }
}
