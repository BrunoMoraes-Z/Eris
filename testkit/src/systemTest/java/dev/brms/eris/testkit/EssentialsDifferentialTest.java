// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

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

    /**
     * The M3 acceptance run: EssentialsX commands (sethome, home, tppos, back, setspawn, spawn,
     * heal, feed, fly, gamemode, time, weather, kit, msg, tp) run as the bot by the {@code
     * essdrive} fixture; each step's line reports what the command did to the player and the world.
     */
    static final FixtureScript ESSENTIALS_COMMANDS =
            FixtureScript.named("essentials-commands")
                    .plugin(TestEnvironment.essentialsPlugin())
                    .plugin(TestEnvironment.essentialsSpawnPlugin())
                    .plugin(TestEnvironment.essdrivePlugin())
                    .awaitConsole("essentials enabled", ".*Using superperms-based permissions.*")
                    .awaitConsole("spawn enabled", ".*EssentialsSpawn.*Starting Metrics.*")
                    .awaitConsole("drive enabled", "drive: enabled")
                    .joinAndStay(
                            "ErisBot",
                            java.time.Duration.ofMinutes(3),
                            "drive: welcome",
                            "drive: scenario done")
                    .awaitConsole("ready op", "drive: ready op=.*")
                    .awaitConsole("sethome", "drive: sethome ran=.*")
                    .awaitConsole("tppos", "drive: tppos ran=.*")
                    .awaitConsole("home", "drive: home ran=.*")
                    .awaitConsole("tppos far", "drive: tppos far ran=.*")
                    .awaitConsole("back", "drive: back ran=.*")
                    .awaitConsole("tppos to spawn site", "drive: tppos to spawn site ran=.*")
                    .awaitConsole("setspawn", "drive: setspawn ran=.*")
                    .awaitConsole("tppos away", "drive: tppos away ran=.*")
                    .awaitConsole("spawn", "drive: spawn ran=.*")
                    .awaitConsole("heal", "drive: heal ran=.*")
                    .awaitConsole("feed", "drive: feed ran=.*")
                    .awaitConsole("fly", "drive: fly ran=.*")
                    .awaitConsole("fly off", "drive: fly off ran=.*")
                    .awaitConsole("gamemode creative", "drive: gamemode creative ran=.*")
                    .awaitConsole("gamemode survival", "drive: gamemode survival ran=.*")
                    .awaitConsole("time", "drive: time ran=.*")
                    .awaitConsole("weather storm", "drive: weather storm ran=.*")
                    .awaitConsole("weather sun", "drive: weather sun ran=.*")
                    .awaitConsole("kit", "drive: kit ran=.*")
                    .awaitConsole("msg", "drive: msg ran=.*")
                    .awaitConsole("tp coordinates", "drive: tp coordinates ran=.*")
                    .awaitConsole("home again", "drive: home again ran=.*")
                    .stop()
                    .build();

    @Test
    void essentialsCommandsDoTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ESSENTIALS_COMMANDS);
        System.out.println(result.markdown());

        result.requireMatch();
        requireOnlyTheKnownProblems(result);
    }

    @Test
    void essentialsBehavesTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(ESSENTIALS);
        System.out.println(result.markdown());

        result.requireMatch();
        requireOnlyTheKnownProblems(result);
    }

    /**
     * Same-name command policy (ADR-023): a line typed by a client, which goes through the server's
     * own command dispatcher and not through {@code Server#dispatchCommand}, reaches EssentialsX
     * for {@code /gamemode} on both servers, and the vanilla command stays reachable as {@code
     * /minecraft:gamemode}. The expected texts are EssentialsX's own, so a server where vanilla won
     * cannot match them.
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
                    // Paper has no eris.toml; on Eris this makes the policy reader run for real.
                    .prepare((target, directory) -> {
                        if (target == DifferentialRun.Target.ERIS) {
                            ErisTomlFixture.put(
                                    directory, "commands", "plugin-overrides-vanilla = true");
                        }
                    })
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
        requireOnlyTheKnownProblems(result);
    }

    private static void requireOnlyTheKnownProblems(Result result) throws java.io.IOException {
        assertThat(
                        QuietLog.ofErisRun(
                                result.script().name(),
                                java.util.List.of(
                                        KnownLogs.ESSENTIALS_SERVER_NOTICE,
                                        KnownLogs.ESSENTIALS_UPDATE_CHECK,
                                        KnownLogs.ESSENTIALS_SLOW_UPDATE_CHECK)))
                .as("Eris log")
                .isEmpty();
    }
}
