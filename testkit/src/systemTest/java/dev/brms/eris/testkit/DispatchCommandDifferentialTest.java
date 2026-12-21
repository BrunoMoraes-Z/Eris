// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;

/**
 * ADR-034 track 3: {@code Bukkit.dispatchCommand} for {@code tp}, {@code give} and an unknown label
 * answers {@code true/true/false} on Paper build 133 and on Eris, and the commands take effect (the
 * bot moved to 100/100 and holds the diamonds). The shape lines pin Paper's label handling: case
 * and repeated spaces are folded, a leading slash and an empty line are unknown.
 */
class DispatchCommandDifferentialTest {

    static final FixtureScript DISPATCH =
            FixtureScript.named("dispatch-command")
                    .plugin(TestEnvironment.dispatchDrivePlugin())
                    .prepare(DispatchCommandDifferentialTest::seedAliasesAndCommandBlocks)
                    .awaitConsole("enabled", "dispatch: enabled")
                    .joinAndStay("ErisBot", java.time.Duration.ofMinutes(2), "dispatch: done")
                    .awaitConsole("ran", "dispatch: ran=.*")
                    .awaitConsole("shape", "dispatch: shape .*")
                    .awaitConsole("effect", "dispatch: effect .*")
                    .awaitConsole("alias", "dispatch: alias=.*")
                    .awaitConsole("alias handler", "dispatch: alias handler .*")
                    .awaitConsole("alias effect", "dispatch: alias effect .*")
                    .awaitConsole("entity", "dispatch: entity=.*")
                    .awaitConsole("entity effect", "dispatch: entity effect .*")
                    .awaitConsole("command block", "dispatch: cb=.*")
                    .stop()
                    .build();

    /**
     * Two aliases (one to a plugin command, one to {@code tp}) in {@code commands.yml} on Paper and
     * in {@code [commands.aliases]} of {@code eris.toml} on Eris, and command blocks switched on.
     */
    private static void seedAliasesAndCommandBlocks(DifferentialRun.Target target, Path directory)
            throws java.io.IOException {
        Path properties = directory.resolve("server.properties");
        String text = Files.isRegularFile(properties) ? Files.readString(properties) : "";
        text =
                text.contains("enable-command-block=")
                        ? text.replaceAll("enable-command-block=\\w*", "enable-command-block=true")
                        : text + "\nenable-command-block=true\n";
        Files.writeString(properties, text);
        if (target == DifferentialRun.Target.ERIS) {
            ErisTomlFixture.put(
                    directory,
                    "commands.aliases",
                    "ddhello = [" + ErisTomlFixture.string("dispatchdrive hello $1-") + "]",
                    "ddtp = [" + ErisTomlFixture.string("tp $1 60 80 60") + "]");
        } else {
            Path commands = directory.resolve("commands.yml");
            String yaml = Files.readString(commands).replace("\r\n", "\n");
            Files.writeString(
                    commands,
                    yaml
                            + (yaml.endsWith("\n") ? "" : "\n")
                            + "  ddhello:\n  - dispatchdrive hello $1-\n"
                            + "  ddtp:\n  - tp $1 60 80 60\n");
        }
    }

    @Test
    void dispatchCommandRunsTheGamesCommandsAsOnPaper() throws Exception {
        Result result = DifferentialRun.both(DISPATCH);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
        assertThat(result.markdown()).contains("dispatch: ran=true/true/false");
        assertThat(result.markdown()).contains("effect x=100 z=100 diamonds=");
        // ADR-034 Amendment B: aliases end to end, a non-player entity, a command block.
        assertThat(result.markdown()).contains("dispatch: alias=ran/ran");
        assertThat(result.markdown()).contains("alias handler args=hello,first,second");
        assertThat(result.markdown()).contains("alias effect x=60 z=60");
        assertThat(result.markdown()).contains("dispatch: entity=true");
        // A non-player entity's source has permission level 0: Paper refuses say and tp, answers
        // true, and the zombie stays at 70/70.
        assertThat(result.markdown()).contains("entity effect x=70 z=70");
        assertThat(result.markdown()).contains("cb=BlockCommandSender name=@ 63 80 60");
    }
}
