// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * Milestone M3 (blocks half) acceptance: the {@code blocks} fixture walks through material facts of
 * blocks, block data, the world functions, reads and writes of blocks (a block entity block
 * included), the border, spawning and the Player basics. The same script runs on the pinned Paper
 * reference and on Eris and every observation must be identical. A difference is a finding about
 * Eris (or about the fixture), never normalised away.
 */
class BlocksDifferentialTest {

    static final FixtureScript BLOCKS =
            FixtureScript.named("blocks")
                    .plugin(TestEnvironment.blocksPlugin())
                    .awaitConsole("enabled", "blocks: enabled")
                    .join("ErisBot", "blocks: welcome", "blocks: scenario done")
                    .awaitConsole("materials", "blocks: materials .*")
                    .awaitConsole("block types", "blocks: block types .*")
                    .awaitConsole("data log", "blocks: data log=.*")
                    .awaitConsole("data matches", "blocks: data matches=.*")
                    .awaitConsole("data slab", "blocks: data slab=.*")
                    .awaitConsole("data invalid", "blocks: data invalid=.*")
                    .awaitConsole("world sea", "blocks: world sea=.*")
                    .awaitConsole("world heights", "blocks: world heights .*")
                    .awaitConsole("world spawn", "blocks: world spawn=.*")
                    .awaitConsole("read column", "blocks: read column .*")
                    .awaitConsole("read ground", "blocks: read ground .*")
                    .awaitConsole("read same", "blocks: read same=.*")
                    .awaitConsole("write stone", "blocks: write stone=.*")
                    .awaitConsole("write log", "blocks: write log=.*")
                    .awaitConsole("write chest", "blocks: write chest=.*")
                    .awaitConsole("write over chest", "blocks: write over chest=.*")
                    .awaitConsole("write update soft", "blocks: write update soft=.*")
                    .awaitConsole("write update force", "blocks: write update force=.*")
                    .awaitConsole("write highest", "blocks: write highest=.*")
                    .awaitConsole("write cleared", "blocks: write cleared=.*")
                    .awaitConsole("border size", "blocks: border size=.*")
                    .awaitConsole("border min", "blocks: border min=.*")
                    .awaitConsole("border reset", "blocks: border reset=.*")
                    .awaitConsole("spawn zombie", "blocks: spawn zombie=.*")
                    .awaitConsole("spawn bolt", "blocks: spawn bolt=.*")
                    .awaitConsole("spawn explosion", "blocks: spawn explosion=.*")
                    .awaitConsole("spawn durations", "blocks: spawn durations=.*")
                    .awaitConsole("player speeds", "blocks: player speeds=.*")
                    .awaitConsole("player effects", "blocks: player effects=.*")
                    .awaitConsole("player equipment", "blocks: player equipment .*")
                    .awaitConsole("player eyes", "blocks: player eyes=.*")
                    .awaitConsole("player presentation", "blocks: player presentation .*")
                    .awaitConsole("player stat", "blocks: player stat=.*")
                    .stop()
                    .build();

    @Test
    void blocksBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(BLOCKS);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
