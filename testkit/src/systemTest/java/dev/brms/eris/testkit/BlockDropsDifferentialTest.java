// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/**
 * ADR-031 Amendment B on the pinned Paper reference and on Eris: the {@code dropsdrive} fixture
 * puts the bot on a platform, and for each case the bot sends a real "start destroying" packet at a
 * torch, which breaks in one hit. The fixture edits {@code BlockBreakEvent} and {@code
 * BlockDropItemEvent} per case and reports what each event showed and what the world holds after:
 * {@code setDropItems(false)} (experience kept, no drop event, no drops), removing, replacing and
 * resizing an item, cancelling the drop event (experience kept), an item added with {@code
 * World#dropItem}, and a creative break (an empty drop event). Both servers must log the same
 * sequence with the same stacks; a difference is a finding about Eris or about the fixture.
 */
class BlockDropsDifferentialTest {

    static final FixtureScript DROPS =
            FixtureScript.named("block-drops")
                    .plugin(TestEnvironment.dropsdrivePlugin())
                    .awaitConsole("enabled", "drops: enabled")
                    .joinAndWalk(
                            "ErisBot",
                            Duration.ofMinutes(4),
                            "drops: welcome",
                            "drops: scenario done")
                    .awaitConsole("set up", "drops: set up .*")
                    // Nothing edited: the drop event lists the torch.
                    .awaitConsole("baseline start", "drops: baseline start .*")
                    .awaitConsole("baseline break", "drops: baseline break .*")
                    .awaitConsole("baseline drops", "drops: baseline drops .*")
                    .awaitConsole("baseline edited", "drops: baseline edited .*")
                    .awaitConsole("baseline result", "drops: baseline result .*")
                    // setDropItems(false): no loot, no drop event, the experience stays.
                    .awaitConsole("dropsoff start", "drops: dropsoff start .*")
                    .awaitConsole("dropsoff break", "drops: dropsoff break .*")
                    .awaitConsole("dropsoff result", "drops: dropsoff result .*")
                    // The item removed from the list.
                    .awaitConsole("removed start", "drops: removed start .*")
                    .awaitConsole("removed break", "drops: removed break .*")
                    .awaitConsole("removed drops", "drops: removed drops .*")
                    .awaitConsole("removed edited", "drops: removed edited .*")
                    .awaitConsole("removed result", "drops: removed result .*")
                    // The item's stack replaced.
                    .awaitConsole("replaced start", "drops: replaced start .*")
                    .awaitConsole("replaced break", "drops: replaced break .*")
                    .awaitConsole("replaced drops", "drops: replaced drops .*")
                    .awaitConsole("replaced edited", "drops: replaced edited .*")
                    .awaitConsole("replaced result", "drops: replaced result .*")
                    // The item's stack changed in place.
                    .awaitConsole("inplace start", "drops: inplace start .*")
                    .awaitConsole("inplace break", "drops: inplace break .*")
                    .awaitConsole("inplace drops", "drops: inplace drops .*")
                    .awaitConsole("inplace edited", "drops: inplace edited .*")
                    .awaitConsole("inplace result", "drops: inplace result .*")
                    // The drop event cancelled: nothing drops, the experience stays.
                    .awaitConsole("cancelled start", "drops: cancelled start .*")
                    .awaitConsole("cancelled break", "drops: cancelled break .*")
                    .awaitConsole("cancelled drops", "drops: cancelled drops .*")
                    .awaitConsole("cancelled edited", "drops: cancelled edited .*")
                    .awaitConsole("cancelled result", "drops: cancelled result .*")
                    // An item added with World#dropItem.
                    .awaitConsole("added start", "drops: added start .*")
                    .awaitConsole("added break", "drops: added break .*")
                    .awaitConsole("added drops", "drops: added drops .*")
                    .awaitConsole("added edited", "drops: added edited .*")
                    .awaitConsole("added result", "drops: added result .*")
                    // A creative break: an empty drop event.
                    .awaitConsole("creative start", "drops: creative start .*")
                    .awaitConsole("creative break", "drops: creative break .*")
                    .awaitConsole("creative drops", "drops: creative drops .*")
                    .awaitConsole("creative edited", "drops: creative edited .*")
                    .awaitConsole("creative result", "drops: creative result .*")
                    // A creative break with an experience amount set: Paper pops it for any
                    // removed block; with setDropItems(false) the event does not fire.
                    .awaitConsole("creativexp start", "drops: creativexp start .*")
                    .awaitConsole("creativexp break", "drops: creativexp break .*")
                    .awaitConsole("creativexp drops", "drops: creativexp drops .*")
                    .awaitConsole("creativexp edited", "drops: creativexp edited .*")
                    .awaitConsole("creativexp result", "drops: creativexp result .*")
                    .awaitConsole("creativeoff start", "drops: creativeoff start .*")
                    .awaitConsole("creativeoff break", "drops: creativeoff break .*")
                    .awaitConsole("creativeoff result", "drops: creativeoff result .*")
                    .stop()
                    .build();

    @Test
    void dropEventsBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(DROPS);
        System.out.println(result.markdown());

        result.requireMatch();
    }
}
