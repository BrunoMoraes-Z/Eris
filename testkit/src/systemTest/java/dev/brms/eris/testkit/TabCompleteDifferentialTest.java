// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.DataFormatException;
import org.junit.jupiter.api.Test;

/**
 * ADR-041: the completion of plugin commands as a client sees it, on Paper build 133 and on Eris.
 * The client sends {@code command_suggestion} requests one at a time and reads {@code
 * command_suggestions}; the bot is not an operator.
 */
class TabCompleteDifferentialTest {

    private static final String BOT = "ErisBot";
    private static final Duration ANSWER = Duration.ofMillis(1500);

    /** A request that always has an answer; it proves that an unanswered one stays unanswered. */
    private static final String KNOWN = "/tabexec ";

    private static final class Session {
        private final MinimalClient client;
        private final List<String> observed = new ArrayList<>();
        private int nextId = 1;

        Session(MinimalClient client) {
            this.client = client;
        }

        /** Sends one line and records the answer and the chat that came with it. */
        void complete(String line) throws IOException, DataFormatException {
            int id = nextId++;
            client.requestSuggestions(id, line);
            List<MinimalClient.PlayPacket> packets = new ArrayList<>(client.collectPackets(ANSWER));
            if (find(packets, id) == null) {
                int known = nextId++;
                client.requestSuggestions(known, KNOWN);
                packets.addAll(client.collectPackets(ANSWER));
                if (find(packets, known) == null) {
                    throw new IllegalStateException("No answer to the known request after " + line);
                }
            }
            MinimalClient.Suggestions answer = find(packets, id);
            String result =
                    answer == null || answer.entries().isEmpty()
                            ? "none"
                            : answer.start() + "+" + answer.length() + " " + answer.entries();
            List<String> chat = MinimalClient.systemChat(packets);
            observed.add("'" + line + "' -> " + result + (chat.isEmpty() ? "" : " chat=" + chat));
        }

        void type(String command) throws IOException, DataFormatException {
            client.sendChatCommand(command);
            observed.add(
                    "/"
                            + command
                            + " -> "
                            + MinimalClient.systemChat(client.collectPackets(ANSWER)));
        }

        private static MinimalClient.Suggestions find(
                List<MinimalClient.PlayPacket> packets, int id)
                throws IOException, DataFormatException {
            for (MinimalClient.Suggestions answer : MinimalClient.suggestions(packets)) {
                if (answer.id() == id) {
                    return answer;
                }
            }
            return null;
        }
    }

    private static List<String> drive(int port) throws Exception {
        try (MinimalClient client = join(port)) {
            client.collectPackets(Duration.ofSeconds(5));
            Session session = new Session(client);
            // 1. A TabCompleter: first argument, second argument, after a double space.
            session.complete("/tabcompleter ");
            session.complete("/tabcompleter alpha ");
            session.complete("/tabcompleter a  b");
            // 2. An executor as completer, no completer, an empty list.
            session.complete("/tabexec ");
            session.complete("/tabplain ");
            session.complete("/tabplain x eri");
            session.complete("/tabplain zz");
            session.complete("/tabempty ");
            // 3. An alias and plugin:label.
            session.complete("/tbal ");
            session.complete("/tabdrive:tabcompleter ");
            // 4. A command the bot may not use, then the same with the permission.
            session.complete("/tabsecret ");
            session.complete("/minecraft:random ");
            session.type("tabgrant");
            session.complete("/tabsecret ");
            // 5. A throwing completer, then a working command of the same plugin.
            for (int i = 0; i < 12; i++) {
                session.complete("/tabboom x");
            }
            session.complete("/tabcompleter ");
            // 6. TabCompleteEvent adds an entry, and cancels.
            session.complete("/tabevent ");
            session.complete("/tabevent add ");
            session.complete("/tabevent cancel ");
            // 7. A plugin command that shadows a vanilla label, and the vanilla one (asked once
            // before the grant too, in step 4).
            session.complete("/random ");
            session.complete("/minecraft:random ");
            // 8. A real plugin.
            session.complete("/essentials ");
            session.complete("/essentials ve");
            return session.observed;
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
        return FixtureScript.named("tab-complete")
                .plugin(TestEnvironment.essentialsPlugin())
                .plugin(TestEnvironment.tabdrivePlugin())
                .awaitConsole("drive enabled", ".*tabdrive: enabled.*")
                .client("tab", TabCompleteDifferentialTest::drive)
                .stop()
                .build();
    }

    private static List<String> texts(DifferentialRun.Observed side) {
        return side.observations().stream().map(DifferentialRun.Observation::text).toList();
    }

    /**
     * Paper gates {@code /random} behind {@code minecraft.command.random}, an operator default
     * ({@code CommandPermissions}, build 133), so before the grant the bot gets nothing. Eris keeps
     * the game's rule, under which everyone may use it. The row must differ exactly so, once.
     */
    private static void requireKnown(List<String> paper, List<String> eris) {
        String row = "tab: '/minecraft:random ' -> ";
        String onPaper = row + "none";
        String onEris = row + "18+0 [reset, roll, value]";
        List<Integer> found = new ArrayList<>();
        for (int i = 0; i < eris.size() && i < paper.size(); i++) {
            if (paper.get(i).equals(onPaper) && eris.get(i).equals(onEris)) {
                found.add(i);
            }
        }
        assertThat(found).as("the known difference of /minecraft:random").hasSize(1);
        eris.set(found.get(0), onPaper);
    }

    @Test
    void pluginCommandsCompleteAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        List<String> paper = texts(result.reference());
        List<String> onEris = new ArrayList<>(texts(result.eris()));
        requireKnown(paper, onEris);
        assertThat(onEris).containsExactlyElementsOf(paper);
        // Equal runs would also pass if nothing was completed.
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            List<String> rows = texts(side);
            assertThat(rows)
                    .as("%s", side.target())
                    .anyMatch(row -> row.contains("alpha-1, beta-1"))
                    .anyMatch(row -> row.contains("'/tabplain x eri' -> ") && row.contains(BOT))
                    .anyMatch(row -> row.contains("[hush]"))
                    .anyMatch(row -> row.contains("'/tabsecret ' -> none"))
                    .anyMatch(row ->
                            row.contains("'/tabboom x' -> none") && row.contains("internal error"))
                    .anyMatch(row -> row.contains("[added, keep]"))
                    .anyMatch(row -> row.contains("[shadowed]"))
                    // After the grant the vanilla command completes on both.
                    .anyMatch(row -> row.contains("'/minecraft:random ' -> 18+0 [reset, roll"));
        }
        java.nio.file.Path eris =
                java.nio.file.Path.of(
                        System.getProperty("eris.test.work"),
                        "servers",
                        "diff-" + result.script().name() + "-eris");
        assertThat(QuietLog.output(eris))
                .noneMatch(line -> line.contains("UnsupportedOperationException"));
    }
}
