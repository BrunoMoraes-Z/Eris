// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-034 part B against Paper build 133. The {@code joinmsg} fixture leaves the line of {@code
 * Plain} alone and gives {@code Custom} a custom join line and no quit line. Two clients are
 * connected, so what the joiner and what another player hears is compared line by line.
 *
 * <p>With the fixture only listening, the joiner hears {@code multiplayer.player.joined} on both
 * servers: on Eris this closes the "joiner does not hear their own join line" difference of the
 * SkinsRestorer differential (known difference 4) whenever a plugin listens to the join event.
 */
class JoinQuitMessageDifferentialTest {

    static final FixtureScript SCRIPT =
            FixtureScript.named("joinmsg")
                    .plugin(TestEnvironment.joinMsgPlugin())
                    .awaitConsole("fixture", "joinmsg: enabled")
                    .joinWatched("Watcher", "Plain")
                    .joinWatched("Watcher", "Custom")
                    .awaitConsole("custom quit seen by the plugin", "joinmsg: quit Custom")
                    .stop()
                    .build();

    @Test
    void theJoinAndQuitLinesAreTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(SCRIPT);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();

        // Spelled out as well, so the test cannot pass on two equally wrong servers.
        String eris = result.eris().observations().toString();
        assertThat(eris).contains("Plain heard on joining: [<multiplayer.player.joined");
        assertThat(eris).contains("CustomJoin Custom");
        assertThat(eris).contains("Watcher heard after Custom left: (nothing)");
        assertThat(eris).doesNotContain("multiplayer.player.left, Custom");
    }
}
