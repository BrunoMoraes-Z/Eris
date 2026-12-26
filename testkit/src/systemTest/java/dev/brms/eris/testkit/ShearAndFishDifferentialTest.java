// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-043 track P3b: {@code PlayerShearEntityEvent}, {@code BlockShearEntityEvent} and {@code
 * PlayerFishEvent} on Paper build 133 and on Eris. A real client shears and fishes; a dispenser
 * shears too. The fixture holds the NMS grant, so the events carry the facade objects.
 */
class ShearAndFishDifferentialTest {

    private static final List<String> LABELS =
            List.of(
                    "shear sheep",
                    "shear sheep refused",
                    "shear sheep set drops",
                    "shear mooshroom",
                    "shear snow golem",
                    "shear bogged",
                    "dispenser",
                    "dispenser refused",
                    "dispenser set drops",
                    "cast refused",
                    "reel in refused",
                    "reel in",
                    "catch changed",
                    "catch refused then taken",
                    "reel in from the ground",
                    "reel in an entity");

    @Test
    void shearingAndFishingAreAskedAlikeOnPaperAndOnEris() throws Exception {
        FixtureScript.Builder script =
                ActionScripts.drive("shear-fish")
                        .prepare((target, server) -> {
                            if (target == DifferentialRun.Target.ERIS) {
                                ErisTomlFixture.grantNms(server, "ActionDrive");
                            }
                        });
        Result result = DifferentialRun.both(ActionScripts.script(script, LABELS));

        ActionScripts.requireSame(result);
        ActionScripts.requireOnBoth(
                result,
                "shear entity=SHEEP",
                "dispenser=244,209,186",
                "STICK=3",
                "fish FISHING",
                "fish BITE",
                "fish CAUGHT_FISH",
                "DIAMOND=2",
                "fish IN_GROUND",
                "fish CAUGHT_ENTITY",
                "fish REEL_IN");
    }
}
