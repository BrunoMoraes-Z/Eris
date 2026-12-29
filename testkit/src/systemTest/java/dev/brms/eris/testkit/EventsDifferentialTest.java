// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * The growth, portal and projectile events of ADR-064 and ADR-065 on Paper build 133 and on Eris,
 * each allowed and refused, with every action done by the game.
 */
class EventsDifferentialTest {

    private static final List<String> LABELS =
            List.of(
                    "coral fades",
                    "coral kept",
                    "leaf decays",
                    "leaf kept",
                    "wheat grows",
                    "wheat kept",
                    "tree grows",
                    "tree refused",
                    "tree unfertilized",
                    "grass fertilized",
                    "grass refused",
                    "tree unprotected",
                    "player meal",
                    "player meal refused",
                    "player tree",
                    "player tree refused",
                    "arrow breaks chorus",
                    "chorus kept",
                    "arrow hurts",
                    "arrow passes",
                    "skeleton shoots",
                    "skeleton refused",
                    "splash poisons",
                    "splash refused",
                    "splash weakened",
                    "lingering cloud",
                    "lingering refused",
                    "portal refused",
                    "portal lit",
                    "item stays",
                    "item without a pair",
                    "item travels",
                    "player stays",
                    "item stays out of the End");

    @Test
    void theGrowthPortalAndProjectileEventsDecideAlikeOnPaperAndOnEris() throws Exception {
        Result result =
                DifferentialRun.both(
                        EventScripts.script(EventScripts.drive("events", "events"), LABELS));
        EventScripts.requireSame(result);
        EventScripts.requireOnBoth(
                result,
                "coral fades: block=DEAD_TUBE_CORAL_BLOCK",
                "coral kept: block=TUBE_CORAL_BLOCK",
                "leaf decays: block=AIR",
                "leaf kept: block=OAK_LEAVES",
                "wheat grows: grown=true",
                "wheat kept: grown=false events=\\[grow WHEAT]",
                "tree grows: root=SPRUCE_LOG .*structure REDWOOD",
                "tree refused: root=SPRUCE_SAPLING",
                "tree unfertilized: root=SPRUCE_SAPLING",
                "grass fertilized: plants=true .*fertilize GRASS_BLOCK",
                "grass refused: plants=false",
                "tree unprotected: root=SPRUCE_LOG crossed=true",
                "player meal: plants=true .*fertilize GRASS_BLOCK player=true",
                "player meal refused: plants=false .*fertilize GRASS_BLOCK player=true",
                "player tree: root=SPRUCE_LOG .*structure REDWOOD bonemeal=true player=true",
                "player tree refused: root=SPRUCE_SAPLING .*structure REDWOOD bonemeal=true",
                "arrow breaks chorus: flower=AIR",
                "chorus kept: flower=CHORUS_FLOWER",
                "arrow hurts: hurt=true",
                "arrow passes: hurt=false",
                "skeleton shoots: .*launch from a skeleton",
                "splash poisons: poisoned=true .*poison",
                "splash refused: poisoned=false",
                "splash weakened: poisoned=false",
                "lingering cloud: clouds=1",
                "lingering refused: clouds=0",
                "portal refused: portal=(FIRE|AIR)",
                "portal lit: portal=NETHER_PORTAL",
                "item stays: items=1",
                "item travels: items=0",
                "player stays: world=NORMAL .*player portal NETHER_PORTAL",
                "item stays out of the End: items=1");
        // Bone meal that fires the fertilize event is no placement, as on Paper.
        assertThat(EventScripts.rows(result.eris()))
                .filteredOn(row -> row.contains("ev: player "))
                .noneMatch(row -> row.contains("place "));
        // A refused shot launches nothing.
        assertThat(EventScripts.rows(result.eris()))
                .filteredOn(row -> row.contains("ev: skeleton refused"))
                .singleElement()
                .asString()
                .contains("bow SKELETON ARROW")
                .doesNotContain("launch from");
        assertThat(QuietLog.ofErisRun(result.script().name(), List.of()))
                .as("quiet Eris log")
                .isEmpty();
    }
}
