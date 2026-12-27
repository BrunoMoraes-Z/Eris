// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/**
 * Milestone M2 acceptance (docs/PLUGIN-ROADMAP.md section 2): the {@code worlds} fixture walks
 * through the world directory, a same-world, a cross-world and an asynchronous teleport, chunk
 * loads, the thread guards and a death, and the same script runs on the pinned Paper reference and
 * on Eris. Every observation must be identical. A difference is a finding about Eris (or about the
 * fixture), never normalised away.
 */
class WorldsDifferentialTest {

    static final FixtureScript WORLDS =
            FixtureScript.named("worlds")
                    .plugin(TestEnvironment.worldsPlugin())
                    .awaitConsole("enabled", "worlds: enabled")
                    // The scenario runs by itself after ErisBot joins and ends with a chat line, so
                    // the client stays until the whole walk is done.
                    // A busy machine stretches the walk past the default step timeout. The
                    // longer limit does not change what must arrive.
                    .joinAndStay(
                            "ErisBot",
                            Duration.ofMinutes(3),
                            "worlds: welcome world=world",
                            "worlds: scenario done")
                    .awaitConsole("world list", "worlds: list=\\S+")
                    .awaitConsole("environments", "worlds: env=\\S+")
                    .awaitConsole("keys", "worlds: keys=\\S+")
                    .awaitConsole("heights", "worlds: heights=\\S+")
                    .awaitConsole("lookups", "worlds: lookup=\\S+")
                    .awaitConsole("game rules", "worlds: rules .*")
                    .awaitConsole("spawn", "worlds: spawn world=\\S+")
                    .awaitConsole("players", "worlds: players=.*")
                    .awaitConsole("player state", "worlds: player type=.*")
                    .awaitConsole("display name", "worlds: display name=\\S+")
                    // ADR-066: dimension facts, spawn settings and ten block rays.
                    .awaitConsole("facts overworld", "worlds: facts world natural=.*")
                    .awaitConsole("spawning overworld", "worlds: spawning world .*")
                    .awaitConsole("facts nether", "worlds: facts world_nether .*")
                    .awaitConsole("spawning nether", "worlds: spawning world_nether .*")
                    .awaitConsole("facts end", "worlds: facts world_the_end .*")
                    .awaitConsole("spawning end", "worlds: spawning world_the_end .*")
                    .awaitConsole("ray 1", "worlds: ray 1 .*")
                    .awaitConsole("ray 2", "worlds: ray 2 .*")
                    .awaitConsole("ray 3", "worlds: ray 3 .*")
                    .awaitConsole("ray 4", "worlds: ray 4 .*")
                    .awaitConsole("ray 5", "worlds: ray 5 .*")
                    .awaitConsole("ray 6", "worlds: ray 6 .*")
                    .awaitConsole("ray 7", "worlds: ray 7 .*")
                    .awaitConsole("ray 8", "worlds: ray 8 .*")
                    .awaitConsole("ray 9", "worlds: ray 9 .*")
                    .awaitConsole("ray 10", "worlds: ray 10 .*")
                    .awaitConsole("same-world teleport", "worlds: tp1 .*")
                    .awaitConsole("cross-world teleport", "worlds: tp2 ok=.*")
                    .awaitConsole("world membership", "worlds: tp2 worlds .*")
                    .awaitConsole(
                            "teleport event",
                            "worlds: PlayerTeleportEvent cause=PLUGIN from=world to=world_nether")
                    .awaitConsole(
                            "changed world event",
                            "worlds: PlayerChangedWorldEvent from=world to=world_nether")
                    .awaitConsole("async teleport start", "worlds: tp3 start .*")
                    .awaitConsole("async teleport", "worlds: tp3 ok=.*")
                    .awaitConsole("async chunk", "worlds: chunk x=40 .*")
                    .awaitConsole("async chunk without generation", "worlds: chunk without .*")
                    .awaitConsole("sync chunk", "worlds: chunk sync .*")
                    .awaitConsole("async thread", "worlds: async main=\\w+")
                    .awaitConsole("async loadChunk guard", "worlds: async loadChunk .*")
                    .awaitConsole("async kick guard", "worlds: async kick .*")
                    .awaitConsole("async reads", "worlds: async reads .*")
                    .awaitConsole("player death", "worlds: PlayerDeathEvent player=ErisBot")
                    // Spawn and death of a mob, with vanilla commands.
                    // Only the start of the answer: vanilla prints the dimension as a key on Paper
                    // and
                    // as a display name on NeoForge.
                    .console("forceload add 8 8", "Marked chunk")
                    // Vanilla, and so NeoForge and Eris, promotes a force-loaded chunk a few ticks
                    // later, and until then selectors do not see an entity in it (Paper sees it at
                    // once). The scenario is about the events, so it waits for the chunk first.
                    .consoleUntil("execute if loaded 8 100 8", "Test passed", "Test failed")
                    .console(
                            "summon minecraft:pig 8 100 8 {CustomName:'\"probe\"'}",
                            "Summoned new probe")
                    .awaitConsole("spawn event", "worlds: spawn type=PIG name=probe")
                    .console("kill @e[name=probe]", "Killed probe")
                    .awaitConsole("entity death event", "worlds: entity-death type=PIG name=probe")
                    .stop()
                    .build();

    @Test
    void worldsBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(WORLDS);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
