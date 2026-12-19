// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * M1 closing item: {@code AsyncPlayerPreLoginEvent} and {@code PlayerLoginEvent} behave on Eris as
 * on the pinned Paper reference (docs/PLUGIN-ROADMAP.md, M1). The {@code login} fixture reports the
 * thread, the result the event starts with and the refusals; the same script runs on both and every
 * observation must be identical: which thread each event runs on, the verdicts the game
 * pre-computes (whitelist), a plugin refusing at either event, and a plugin letting a refused
 * player in.
 */
class LoginDifferentialTest {

    static final FixtureScript LOGIN =
            FixtureScript.named("login")
                    .plugin(TestEnvironment.loginPlugin())
                    .awaitConsole("fixture enabled", "login: enabled")
                    .join("Alice")
                    .awaitConsole(
                            "alice pre",
                            "login: pre Alice main=\\w+ result=\\w+ addr=\\w+ uuid=\\w+")
                    .awaitConsole(
                            "alice login",
                            "login: login Alice main=\\w+ result=\\w+ online=\\d+ known=\\w+")
                    .joinRefused("DenyBob")
                    .awaitConsole(
                            "bob pre",
                            "login: pre DenyBob main=\\w+ result=\\w+ addr=\\w+ uuid=\\w+")
                    .joinRefused("LateEve")
                    .awaitConsole(
                            "eve login",
                            "login: login LateEve main=\\w+ result=\\w+ online=\\d+ known=\\w+")
                    .join("SlowIvy")
                    .awaitConsole(
                            "ivy login",
                            "login: login SlowIvy main=\\w+ result=\\w+ online=\\d+ known=\\w+")
                    // The game's whitelist verdict reaches PlayerLoginEvent, which may override it.
                    .console("whitelist on", "(Whitelist is now turned on|Turned on the whitelist)")
                    .joinRefused("PlainJo")
                    .awaitConsole(
                            "plain login",
                            "login: login PlainJo main=\\w+ result=\\w+ online=\\d+ known=\\w+")
                    .join("VipZed")
                    .awaitConsole(
                            "vip login",
                            "login: login VipZed main=\\w+ result=\\w+ online=\\d+ known=\\w+")
                    .console(
                            "whitelist off",
                            "(Whitelist is now turned off|Turned off the whitelist)")
                    // Kicks: a plugin kick (cancelled for Stay*), a command kick with a changed
                    // reason and leave message for Msg*, and a plain one.
                    .joinThenKick("StayAmy", "lpkick StayAmy", "login: lpkick StayAmy found=\\w+")
                    .awaitConsole(
                            "stay kick",
                            "login: kick StayAmy main=\\w+ cause=\\w+ reason=.* leave=.*")
                    .joinThenKick("MsgGus", "lpkick MsgGus", "login: lpkick MsgGus found=\\w+")
                    .awaitConsole(
                            "msg kick",
                            "login: kick MsgGus main=\\w+ cause=\\w+ reason=.* leave=.*")
                    .awaitConsole("msg leave", "bye MsgGus")
                    .joinThenKick("Plain", "kick Plain", "Kicked Plain: .*")
                    .awaitConsole(
                            "plain kick",
                            "login: kick Plain main=\\w+ cause=\\w+ reason=.* leave=.*")
                    .stop()
                    .build();

    @Test
    void loginEventsBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(LOGIN);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }
}
