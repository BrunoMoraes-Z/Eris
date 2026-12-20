// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import dev.brms.eris.testkit.FixtureScript.ClientCommand;
import org.junit.jupiter.api.Test;

/**
 * M3 acceptance of EssentialsX (roadmap, F5 target list): the real EssentialsX and EssentialsXSpawn
 * (2.21.0, used as black boxes) enable on Paper and on Eris, a player joins, and the console
 * answers the same to a few commands. A difference, or a plugin that does not enable, is a finding
 * about Eris: the unsupported-method errors name what is missing.
 */
class EssentialsDifferentialTest {

    static final FixtureScript ESSENTIALS =
            FixtureScript.named("essentials")
                    .plugin(TestEnvironment.essentialsPlugin())
                    .plugin(TestEnvironment.essentialsSpawnPlugin())
                    // No NMS grant: EssentialsX only loads org.bukkit.craftbukkit.CraftServer by
                    // name, and
                    // Eris serves that one name to every plugin (ADR-012 amendment).
                    .awaitConsole("essentials enabled", ".*Using superperms-based permissions.*")
                    .awaitConsole("spawn enabled", ".*EssentialsSpawn.*Starting Metrics.*")
                    .join("ErisBot")
                    .stop()
                    .build();

    @Test
    void essentialsBehavesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ESSENTIALS);
        System.out.println(result.markdown());

        result.requireMatch();
    }

    /**
     * Same-name command policy (ADR-014, Amendment B): a line typed by a client, which goes through
     * the server's own command dispatcher and not through {@code Server#dispatchCommand}, reaches
     * EssentialsX for {@code /gamemode} on both servers, and the vanilla command stays reachable as
     * {@code /minecraft:gamemode}. The expected texts are EssentialsX's own, so a server where
     * vanilla won cannot match them.
     */
    static final FixtureScript ESSENTIALS_SAME_NAME =
            FixtureScript.named("essentials-same-name")
                    .plugin(TestEnvironment.essentialsPlugin())
                    .awaitConsole("essentials enabled", ".*Using superperms-based permissions.*")
                    // Seeded, not `op ErisBot`: for a name that never joined, vanilla's `op` stores
                    // a
                    // UUID that differs from the offline one the login uses (observed: Eris
                    // ops.json
                    // held 8ee3fdb4-..., Paper's a87a44e5-...), which leaves the bot without
                    // permission on Eris for a reason that is not under test.
                    .file(
                            "ops.json",
                            "[{\"uuid\":\"a87a44e5-d170-3038-b424-538cfcc89e98\","
                                    + "\"name\":\"ErisBot\",\"level\":4,"
                                    + "\"bypassesPlayerLimit\":false}]")
                    // Paper ignores this file; on Eris it makes the policy parser run for real.
                    .file("config/eris/commands.toml", "plugin-overrides-vanilla = true\n")
                    .joinThenCommands(
                            "ErisBot",
                            ClientCommand.of(
                                    "gamemode creative", "Set game mode creative for ErisBot"),
                            ClientCommand.of(
                                    "minecraft:gamemode survival",
                                    "commands.gamemode.success.self"))
                    .stop()
                    .build();

    @Test
    void aClientTypedGamemodeReachesEssentialsOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ESSENTIALS_SAME_NAME);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
