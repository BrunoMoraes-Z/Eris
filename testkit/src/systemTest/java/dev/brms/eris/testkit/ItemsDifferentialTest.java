// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import dev.brms.eris.testkit.DifferentialRun.Target;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/**
 * Milestone M3 acceptance: the {@code items} fixture walks through materials, stacks, metas, the
 * item factory, serialisation, registries, the player inventory, a custom inventory and its events,
 * a dropped item and the YAML form of stacks, players and profiles. The same script runs on the
 * pinned Paper reference and on Eris and every observation must be identical. A difference is a
 * finding about Eris (or about the fixture), never normalised away.
 *
 * <p>The YAML step also runs with the CraftBukkit facade, alone: the rest of the script has one
 * known difference there ({@code PlayerInventory#getHolder() == player} is false), which is not
 * about saved types.
 */
class ItemsDifferentialTest {

    private static FixtureScript.Builder items(String name) {
        return FixtureScript.named(name)
                .plugin(TestEnvironment.itemsPlugin())
                .awaitConsole("enabled", "items: enabled")
                .join("ErisBot", "items: welcome", "items: scenario done");
    }

    private static FixtureScript.Builder yaml(FixtureScript.Builder script) {
        for (String value :
                List.of("slot", "clone", "list", "meta", "player", "offline", "profile")) {
            script.awaitConsole("yaml " + value, "items: yaml " + value + " .*");
        }
        return script;
    }

    @Test
    void itemsBehaveTheSameOnPaperAndOnEris() throws Exception {
        FixtureScript.Builder script =
                items("items")
                        .awaitConsole("material sword", "items: material sword .*")
                        .awaitConsole("material stone", "items: material stone .*")
                        .awaitConsole("material lookup", "items: material lookup=.*")
                        .awaitConsole("stack", "items: stack DIAMOND_SWORDx1 .*")
                        .awaitConsole("stack enchants", "items: stack enchants=.*")
                        .awaitConsole("stack compare", "items: stack compare .*")
                        .awaitConsole("stack zero", "items: stack zero=.*")
                        .awaitConsole("stack clone", "items: stack clone .*")
                        .awaitConsole("stack serialize", "items: stack serialize .*")
                        .awaitConsole("factory parsed", "items: factory parsed=.*")
                        .awaitConsole("factory short", "items: factory short=.*")
                        .awaitConsole("factory invalid", "items: factory invalid=.*")
                        .awaitConsole("factory meta", "items: factory meta .*")
                        .awaitConsole("registry material", "items: registry material=.*")
                        .awaitConsole("registry enchantment", "items: registry enchantment=.*")
                        .awaitConsole("registry item", "items: registry item .*")
                        .awaitConsole("inventory size", "items: inventory size=.*")
                        .awaitConsole("inventory add", "items: inventory add .*")
                        .awaitConsole("inventory pearls", "items: inventory pearls .*")
                        .awaitConsole("inventory contains", "items: inventory contains=.*")
                        .awaitConsole("inventory remove", "items: inventory remove .*")
                        .awaitConsole("inventory slots", "items: inventory slots .*")
                        .awaitConsole("inventory mirror", "items: inventory mirror=.*")
                        .awaitConsole("inventory armor", "items: inventory armor=.*")
                        .awaitConsole("inventory empty slot", "items: inventory empty slot=.*")
                        .awaitConsole("inventory cleared", "items: inventory cleared=.*")
                        .awaitConsole("custom", "items: custom size=.*")
                        .awaitConsole("open event", "items: InventoryOpenEvent .*")
                        .awaitConsole("custom open", "items: custom open .*")
                        .awaitConsole("close event", "items: InventoryCloseEvent .*")
                        .awaitConsole("custom closed", "items: custom closed .*")
                        .awaitConsole("custom size10", "items: custom size10=.*")
                        .awaitConsole("drop", "items: drop item=.*")
                        .awaitConsole("drop changed", "items: drop changed=.*");

        Result result = DifferentialRun.both(yaml(script).stop().build());
        System.out.println(result.markdown());

        result.requireMatch();
    }

    @Test
    void savedTypesAreTheSameWithTheCraftBukkitFacade() throws Exception {
        AtomicReference<Path> eris = new AtomicReference<>();
        FixtureScript.Builder script =
                items("items-facade")
                        .prepare((target, directory) -> {
                            if (target == Target.ERIS) {
                                ErisTomlFixture.grantNms(directory, "Items");
                                eris.set(directory);
                            }
                        });
        for (String step :
                List.of(
                        "materials",
                        "stacks",
                        "factory",
                        "registries",
                        "inventory",
                        "custom",
                        "drop")) {
            script.file("plugins/Items/skip-" + step, "");
        }

        Result result = DifferentialRun.both(yaml(script).stop().build());
        System.out.println(result.markdown());

        assertThat(eris.get().resolve("logs/latest.log"))
                .content(StandardCharsets.UTF_8)
                .contains("The CraftBukkit facade is on");
        result.requireMatch();
    }
}
