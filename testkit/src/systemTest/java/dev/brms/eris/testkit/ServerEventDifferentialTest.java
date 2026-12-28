// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * ADR-070, track S: the server and whitelist events behave on Eris as on the pinned Paper
 * reference. The fixture has no login listener, so the unlisted player it lets in shows that the
 * whitelist check alone postpones the game's first verdict.
 */
class ServerEventDifferentialTest {

    static final FixtureScript SERVER =
            FixtureScript.named("server-events")
                    .plugin(TestEnvironment.serverdrivePlugin())
                    .awaitConsole("fixture enabled", "server: enabled")
                    .console("srvticks", "server: ticks heard=\\w+ consecutive=\\w+ .*")
                    // the whitelist: toggle, entries (one add and one removal refused)
                    .console("whitelist on", "server: toggle true before=\\w+")
                    .console("whitelist add Listed", "server: wl ADDED Listed cancelled=\\w+")
                    .console("whitelist add RefusedRay", "server: wl ADDED RefusedRay .*")
                    .console("whitelist add FixedFay", "server: wl ADDED FixedFay .*")
                    .console("whitelist remove Listed", "server: wl REMOVED Listed .*")
                    .console("whitelist list", "There (are|is) .*whitelisted player.*")
                    // the login check, with no PlayerLoginEvent listener
                    .join("LetInLou")
                    .awaitConsole("let in", "server: verify LetInLou .*")
                    .joinRefused("Stranger")
                    .awaitConsole("stranger", "server: verify Stranger .*")
                    .joinRefused("RefusedRay")
                    .awaitConsole("refused listed", "server: verify RefusedRay .*")
                    .console("ban BannedBo", "Banned BannedBo.*")
                    .joinRefused("BannedBo")
                    .console("whitelist off", "server: toggle false before=\\w+")
                    // reload
                    .console("minecraft:reload", "server: reloaded \\w+")
                    // broadcasts
                    .console("srvcast cast-loud", "server: cast cast-loud sent=\\d+")
                    .awaitConsole("loud event", "server: broadcast cast-loud recipients=\\d+")
                    .console("srvcast cast-quiet", "server: cast cast-quiet sent=\\d+")
                    // failures
                    .console("srvboom", "server: exception \\w+ root=boom")
                    .console("srvtask", "server: exception \\w+ root=task boom")
                    .console("srvevent", "server: exception \\w+ root=event boom")
                    .stop()
                    .build();

    @Test
    void serverEventsBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(SERVER);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }
}
