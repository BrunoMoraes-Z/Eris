// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ADR-057 track 5 step 4 (ADR-071 W2) on the pinned Paper reference and on Eris: the {@code
 * horsedrive} fixture calls the members of {@code AbstractHorse} and of its inventory on the
 * vanilla horses. Every line must be the same.
 */
class HorseDifferentialTest {

    private static final String[] ROWS = {
        "HORSE",
        "DONKEY",
        "MULE",
        "SKELETON_HORSE",
        "ZOMBIE_HORSE",
        "LLAMA",
        "TRADER_LLAMA",
        "CAMEL",
    };

    /** What each written value must read on both servers. */
    private static final Map<String, String> VALUES =
            Map.of(
                    "SLIME", "size=3",
                    "SHEEP", "color=LIGHT_BLUE sheared=true",
                    "SHULKER", "was=null color=RED peek=0.5",
                    "PIGLIN", "baby=true adult=true immune=true slots=8 first=DIAMONDx3",
                    "ENDER_DRAGON", "phase=CHARGE_PLAYER",
                    "STRIDER", "saddle=true",
                    "DRAGON_FIREBALL", "yield=1.0 then=2.0 direction=0.0,0.5,0.0",
                    "VILLAGER", "slots=8 first=BREADx2",
                    "COW", "arrows=3");

    private static final String[] MOBS = {
        "SLIME",
        "MAGMA_CUBE",
        "TURTLE",
        "WITCH",
        "WARDEN",
        "PIGLIN",
        "ENDER_DRAGON",
        "DRAGON_FIREBALL",
        "SHEEP",
        "STRIDER",
        "SHULKER",
        "PUFFERFISH",
        "ELDER_GUARDIAN",
        "BAT",
        "EVOKER",
        "ILLUSIONER",
        "SKELETON_HORSE",
        "HORSE",
    };

    @Test
    void theHorseMembersAndTheMobTypesAnswerAsOnPaper() throws Exception {
        run("horse-members", "horsedrive", false);
    }

    @Test
    void theyDoSoWithTheCraftBukkitFacade() throws Exception {
        run("horse-members-facade", "horsedrive facade", true);
    }

    private static void run(String name, String command, boolean facade) throws Exception {
        FixtureScript.Builder script =
                FixtureScript.named(name)
                        .plugin(TestEnvironment.horseDrivePlugin())
                        .prepare((target, server) -> {
                            // A grant loads the CraftBukkit facade.
                            if (facade && target == DifferentialRun.Target.ERIS) {
                                ErisTomlFixture.grantNms(server, "HorseDrive");
                            }
                        })
                        .awaitConsole("enabled", "horses: enabled")
                        .console(command, "horses: done yes");
        for (String row : ROWS) {
            script.awaitConsole(row, "horses: " + row + ": .*");
        }
        for (String mob : MOBS) {
            script.awaitConsole(mob, "horses: mob " + mob + ": .*");
        }
        script.awaitConsole("beacon", "horses: BEACON: .*");
        for (String value : VALUES.keySet()) {
            script.awaitConsole("value " + value, "horses: value " + value + ": .*");
        }
        script.awaitConsole("heard", "horses: heard .*");
        if (facade) {
            script.awaitConsole("facade", "horses: facade=.*");
        }

        Result result = DifferentialRun.both(script.stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
        // Equal lines alone would also pass if both failed: what each side must have shown.
        String lines = result.markdown();
        for (String row : ROWS) {
            assertThat(lines)
                    .contains("horses: " + row + ": shape horse=true")
                    .containsPattern("horses: " + row + ": .*saddle=SADDLE SADDLE;");
        }
        for (String mob : MOBS) {
            assertThat(lines)
                    .contains("horses: mob " + mob + ": returned=true listed=true event=true");
        }
        assertThat(lines).contains("horses: BEACON: state=true");
        VALUES.forEach(
                (mob, read) -> assertThat(lines).contains("horses: value " + mob + ": " + read));
        assertThat(lines)
                .contains("damage:slime=2")
                .contains("death:slime=2")
                .contains("damage:sheep=BLUE")
                .contains("death:sheep=BLUE");
        if (facade) {
            assertThat(lines).contains("horses: facade=true");
        }
    }
}
