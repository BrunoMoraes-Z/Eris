// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import org.junit.jupiter.api.Test;

/**
 * ADR-070, track S: the server and whitelist events behave on Eris as on the pinned Paper
 * reference. The fixture has no login listener, so the unlisted player it lets in shows that the
 * whitelist check alone postpones the game's first verdict. The names are lower case because the
 * game lowers the name of an offline player a command looks up, and Paper does not; the names a
 * command takes must not be real accounts, which the lookup would answer with their casing.
 */
class ServerEventDifferentialTest {

    static final FixtureScript SERVER =
            FixtureScript.named("server-events")
                    .plugin(TestEnvironment.serverdrivePlugin())
                    .awaitConsole("fixture enabled", "server: enabled")
                    .console("srvticks", "server: ticks heard=\\w+ consecutive=\\w+ .*")
                    // the whitelist: toggle, entries (one add and one removal refused)
                    .console("whitelist on", "server: toggle true before=\\w+")
                    .console("whitelist add zq7listed", "server: wl ADDED zq7listed cancelled=\\w+")
                    .console("whitelist add refusedzq7", "server: wl ADDED refusedzq7 .*")
                    .console("whitelist add fixedzq7", "server: wl ADDED fixedzq7 .*")
                    .console("whitelist remove zq7listed", "server: wl REMOVED zq7listed .*")
                    .console("whitelist list", "There (are|is) .*whitelisted player.*")
                    // the login check, with no PlayerLoginEvent listener
                    .join("letinlou")
                    .awaitConsole("let in", "server: verify letinlou .*")
                    .joinRefused("stranger")
                    .awaitConsole("stranger", "server: verify stranger .*")
                    .joinRefused("refusedzq7")
                    .awaitConsole("refused listed", "server: verify refusedzq7 .*")
                    .console("whitelist off", "server: toggle false before=\\w+")
                    // reload
                    .console("minecraft:reload", "server: reloaded \\w+")
                    // broadcasts
                    .console("srvcast cast-loud", "server: cast cast-loud delivered=\\w+")
                    .awaitConsole("loud event", "server: broadcast cast-loud recipients=\\d+")
                    .console("srvcast cast-quiet", "server: cast cast-quiet delivered=\\w+")
                    // failures
                    .console("srvboom", "server: exception \\w+ root=boom")
                    .console("srvtask", "server: exception \\w+ root=task boom")
                    .console("srvevent", "server: exception \\w+ root=event boom")
                    .stop()
                    .build();

    // ADR-072, piece C2. No player joins: a server resource pack would hold the join.
    private static final String SETTINGS =
            String.join(
                    "\n",
                    "level-type=flat",
                    "generate-structures=false",
                    "allow-flight=true",
                    "hide-online-players=true",
                    "log-ips=false",
                    "max-world-size=12345",
                    "enforce-whitelist=false",
                    "resource-pack=http\\://127.0.0.1/pack.zip",
                    "resource-pack-sha1=0123456789abcdef0123456789abcdef01234567",
                    "resource-pack-prompt={\"text\"\\:\"Take it\",\"color\"\\:\"red\"}",
                    "require-resource-pack=true",
                    "");

    static final FixtureScript FACTS =
            FixtureScript.named("server-facts")
                    .plugin(TestEnvironment.serverdrivePlugin())
                    .file(
                            "world/datapacks/erisprobe/pack.mcmeta",
                            "{\"pack\":{\"pack_format\":1,\"description\":\"probe\"}}")
                    .prepare((target, directory) ->
                            Files.writeString(
                                    directory.resolve("server.properties"),
                                    SETTINGS,
                                    StandardOpenOption.APPEND))
                    .awaitConsole("fixture enabled", "server: enabled")
                    .console("srvfacts", "server: facts done")
                    .collectConsole("server: fact .*")
                    .console("srvwrites", "server: writes done")
                    .collectConsole("server: write .*")
                    .stop()
                    .build();

    @Test
    void serverFactsAndSwitchesAnswerAsOnPaper() throws Exception {
        Result result = DifferentialRun.both(FACTS);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }

    @Test
    void serverEventsBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(SERVER);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }
}
