// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import org.assertj.core.api.SoftAssertions;
import org.junit.jupiter.api.Test;

/**
 * {@code ServerCommandEvent} and {@code RemoteServerCommandEvent} (ADR-067) on the pinned Paper
 * reference and on Eris: the console, RCON and a command block, each allowed, cancelled and
 * rewritten; then LuckPerms, which refuses {@code /op} through both events when told to.
 */
class ServerCommandDifferentialTest {

    private static final String PASSWORD = "eris-test";
    private static final String AT = "0 200 0";

    /** Switches RCON and command blocks on; the port is left in {@code port} for the client. */
    private static FixtureScript.Prepare remoteConsole(AtomicInteger port) {
        return (target, directory) -> {
            port.set(TestEnvironment.freePort());
            Files.writeString(
                    directory.resolve("server.properties"),
                    "enable-rcon=true\nrcon.port="
                            + port.get()
                            + "\nrcon.password="
                            + PASSWORD
                            + "\nenable-command-block=true\n",
                    StandardCharsets.UTF_8,
                    StandardOpenOption.APPEND);
        };
    }

    private static FixtureScript.ClientAction rcon(AtomicInteger port, String... commands) {
        return game -> {
            List<String> answers = new ArrayList<>();
            try (RconClient client = new RconClient(port.get(), PASSWORD)) {
                for (String command : commands) {
                    answers.add(command + " -> " + client.command(command).strip());
                }
            }
            return answers;
        };
    }

    private static FixtureScript.Builder block(
            FixtureScript.Builder script, String command, String seen) {
        return script.console("setblock " + AT + " air", ".*(Changed the block|Could not set).*")
                .console(
                        "setblock " + AT + " command_block{Command:\"" + command + "\",auto:1b}",
                        ".*Changed the block.*")
                .awaitConsole("block " + command, seen)
                .console(
                        "data get block " + AT + " SuccessCount",
                        "has the following block data: \\d+");
    }

    @Test
    void theConsoleRconAndCommandBlocksMatchPaper() throws Exception {
        AtomicInteger port = new AtomicInteger();
        FixtureScript.Builder script =
                FixtureScript.named("server-command")
                        .plugin(TestEnvironment.cmddrivePlugin())
                        .prepare(remoteConsole(port))
                        .awaitConsole("drive enabled", "cmddrive: enabled")
                        .console("forceload add 0 0", "force loaded")
                        .console("cmdecho plain", "cmd-ran-server cmdecho plain")
                        .console("cmdcancel", "cmd-server .* cmdcancel")
                        .console("/blockme", "cmd-server .* /blockme")
                        .console("cmdrewrite console", "cmd-ran-server cmdecho rewritten console")
                        .client(
                                "rcon",
                                rcon(
                                        port,
                                        "cmdecho remote",
                                        "cmdecho translate",
                                        "say blockme",
                                        "cmdrewrite remote",
                                        "list"));
        block(script, "say allowed", "cmd-server .* say allowed");
        // The console's setblock line must not name the cancel word the fixture looks for.
        block(script, "cmdcancel", "cmd-server .* sender=block .* cmdcancel");
        block(script, "/cmdrewrite block", "cmd-ran-server cmdecho rewritten block");
        script.collectConsole("cmd-(server|ran-server) .*").stop();

        DifferentialRun.Result result = DifferentialRun.both(script.build());
        System.out.println(result.markdown());

        result.requireMatch();
        SoftAssertions soft = new SoftAssertions();
        // The events did fire on the reference.
        for (String expected :
                List.of(
                        "ServerCommandEvent sender=console",
                        "RemoteServerCommandEvent sender=rcon",
                        "ServerCommandEvent sender=block")) {
            soft.assertThat(result.reference().observations())
                    .anyMatch(o -> o.text().contains(expected));
        }
        soft.assertAll();
    }

    @Test
    void luckPermsRefusesOpOnBothAsOnPaper() throws Exception {
        AtomicInteger port = new AtomicInteger();
        FixtureScript script =
                LuckPermsDifferentialTest.luckPermsOnly("server-command-luckperms")
                        .file("plugins/LuckPerms/config.yml", "server: global\nenable-ops: false\n")
                        .prepare(remoteConsole(port))
                        .awaitConsole("luckperms enabled", "Successfully enabled\\.")
                        .console("op Someone", "(?i)(vanilla OP|server operator).*")
                        .client("rcon", rcon(port, "op Other", "deop Other"))
                        .awaitFile("ops.json", "\\[\\s*\\]")
                        .stop()
                        .build();

        DifferentialRun.Result result = DifferentialRun.both(script);
        System.out.println(result.markdown());
        LuckPermsDifferentialTest.keepLibraries("diff-server-command-luckperms-paper");

        result.requireMatch();
    }
}
