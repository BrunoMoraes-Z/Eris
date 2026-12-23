// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * ADR-039 T5: {@code PlayerCommandPreprocessEvent} on Paper build 133 and on Eris, with the real
 * WorldGuard 7.0.12 blocking commands in a region and a fixture plugin that cancels and rewrites.
 * The client types the lines: unsigned commands as {@code chat_command}, commands with a signed
 * argument ({@code /msg}, {@code /me}) as {@code chat_command_signed} without signatures, which an
 * offline server accepts. So the signed handler runs, but no real signature chain is exercised.
 */
class CommandProtectionDifferentialTest {

    private static final String BOT = "ErisBot";
    private static final Duration PER_LINE = Duration.ofSeconds(2);

    /**
     * One typed line and the word to look for in any packet that is not system chat: the word
     * reaches such a packet only if the game really sent the message of {@code /msg} or {@code
     * /me}.
     */
    private record Line(String text, boolean signed, String delivered) {}

    private static final List<Line> LINES =
            List.of(
                    new Line("cmdecho plain", false, null),
                    new Line("cmdrewrite a b", false, null),
                    new Line("cmdnoslash", false, null),
                    new Line("cmdcancel", false, null),
                    // Player#chat with a slash line fires the event too.
                    new Line("cmdchat", false, null),
                    new Line("cmdtomsg rewritten1", false, "rewritten1"),
                    new Line("msg ErisBot unsigned2", false, "unsigned2"),
                    // The signature trap: a cancelled signed command, then another one.
                    new Line("msg ErisBot blockme3", true, "blockme3"),
                    new Line("msg ErisBot signed4", true, "signed4"),
                    // Blocked by the region.
                    new Line("wgblocked", false, null),
                    new Line("me blocked5", true, "blocked5"),
                    new Line("msg ErisBot signed6", true, "signed6"),
                    new Line("cmdecho hunter2secret", false, null),
                    new Line("cmdecho alive", false, null));

    private static List<String> type(int port) throws Exception {
        try (MinimalClient client = join(port)) {
            client.collectPackets(Duration.ofSeconds(5));
            List<String> observed = new ArrayList<>();
            for (Line line : LINES) {
                if (line.signed()) {
                    client.sendSignedChatCommand(line.text());
                } else {
                    client.sendChatCommand(line.text());
                }
                List<MinimalClient.PlayPacket> packets = client.collectPackets(PER_LINE);
                String chat =
                        String.join(
                                " | ",
                                MinimalClient.systemChat(packets).stream()
                                        .filter(text -> !text.startsWith("<chat.type.admin"))
                                        .toList());
                String delivered =
                        line.delivered() == null
                                ? ""
                                : " delivered="
                                        + MinimalClient.outsideSystemChat(
                                                packets, line.delivered());
                observed.add("/" + line.text() + " -> [" + chat + "]" + delivered);
            }
            return observed;
        }
    }

    private static MinimalClient join(int port) throws Exception {
        Exception last = null;
        for (int attempt = 0; attempt < 20; attempt++) {
            MinimalClient client = null;
            try {
                client = MinimalClient.connect("127.0.0.1", port, Duration.ofSeconds(20));
                MinimalClient.JoinResult result = client.join("127.0.0.1", port, BOT);
                if (!result.joined()) {
                    throw new IllegalStateException("refused: " + result.disconnectReason());
                }
                return client;
            } catch (Exception e) {
                if (client != null) {
                    client.close();
                }
                last = e;
                Thread.sleep(250);
            }
        }
        throw last;
    }

    static FixtureScript script() {
        return FixtureScript.named("command-worldguard")
                .plugin(TestEnvironment.worldEditPlugin())
                .plugin(TestEnvironment.worldGuardPlugin())
                .plugin(TestEnvironment.cmddrivePlugin())
                .file("plugins/WorldEdit/config.yml", WorldEditDifferentialTest.OPT_IN)
                .awaitConsole("drive enabled", ".*cmddrive: enabled.*")
                .console(
                        "rg flag -w world __global__ blocked-cmds /wgblocked,/me",
                        ".*Region flag blocked-cmds set on.*")
                .client("typed", CommandProtectionDifferentialTest::type)
                .stop()
                .build();
    }

    @Test
    void commandsAreSeenBlockedAndRewrittenAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(result.differences()).isEmpty();
        assertThat(QuietLog.ofErisRun(result.script().name())).as("quiet Eris log").isEmpty();
        // Equal runs would also pass if nothing happened.
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            List<String> rows =
                    side.observations().stream().map(DifferentialRun.Observation::text).toList();
            assertThat(rows)
                    .as("%s", side.target())
                    .anyMatch(row -> row.contains("cmd-ran cmdecho rewritten a b"))
                    .anyMatch(row -> row.contains("rewritten1") && row.endsWith("true"))
                    .anyMatch(row -> row.contains("/msg ErisBot signed4") && row.endsWith("true"))
                    .anyMatch(row -> row.contains("/msg ErisBot blockme3") && row.endsWith("false"))
                    .anyMatch(row -> row.contains("/me blocked5") && row.endsWith("false"))
                    .anyMatch(row -> row.contains("cmd-ran cmdecho alive"))
                    .anyMatch(row ->
                            row.contains("cmd-ran cmdecho rewritten viachat")
                                    && row.contains("cancelled=true /cmdcancel")
                                    && row.contains("cmd-ran /cmdslash"));
        }
        // Eris itself never logs what was typed.
        Pattern secret = Pattern.compile("hunter2secret");
        assertThat(QuietLog.output(erisDirectory(result.script().name())))
                .noneMatch(line -> secret.matcher(line).find());
    }

    private static java.nio.file.Path erisDirectory(String script) {
        return java.nio.file.Path.of(
                System.getProperty("eris.test.work"), "servers", "diff-" + script + "-eris");
    }
}
