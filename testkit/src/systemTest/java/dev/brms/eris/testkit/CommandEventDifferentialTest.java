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
 * {@code UnknownCommandEvent} and {@code AsyncPlayerSendSuggestionsEvent} (ADR-070) on the pinned
 * Paper reference and on Eris: what the plugin is told, and what the client gets when the plugin
 * changes it. The chat of a message left alone is not compared: Paper sends one message, official
 * NeoForge, which Eris keeps, two.
 */
class CommandEventDifferentialTest {

    private static final String BOT = "ErisBot";
    private static final Duration ANSWER = Duration.ofMillis(1500);
    // Not a line the fixture reports: Paper answers nothing for an empty list, so this is asked
    // too.
    private static final String KNOWN = "/tell ";

    private static List<String> drive(int port) throws Exception {
        try (MinimalClient client = join(port)) {
            client.collectPackets(Duration.ofSeconds(5));
            List<String> observed = new ArrayList<>();
            for (String typed : List.of("nothinghere abc", "time set erisbad")) {
                client.sendChatCommand(typed);
                client.collectPackets(ANSWER);
            }
            for (String typed : List.of("hushme", "swapme now", "time set swap")) {
                client.sendChatCommand(typed);
                observed.add(
                        "/"
                                + typed
                                + " -> "
                                + MinimalClient.systemChat(client.collectPackets(ANSWER)));
            }
            int id = 1;
            for (String line :
                    List.of(
                            "/msg ",
                            "/msg q",
                            "/msg E",
                            "/msg Er",
                            "/msg zz",
                            "/evanswer ",
                            "/evcmd ")) {
                observed.add(complete(client, id, line));
                id += 2;
            }
            return observed;
        }
    }

    private static String complete(MinimalClient client, int id, String line)
            throws IOException, DataFormatException {
        client.requestSuggestions(id, line);
        List<MinimalClient.PlayPacket> packets = new ArrayList<>(client.collectPackets(ANSWER));
        if (find(packets, id) == null) {
            client.requestSuggestions(id + 1, KNOWN);
            packets.addAll(client.collectPackets(ANSWER));
            if (find(packets, id + 1) == null) {
                throw new IllegalStateException("No answer to the known request after " + line);
            }
        }
        MinimalClient.Suggestions answer = find(packets, id);
        return "'"
                + line
                + "' -> "
                + (answer == null || answer.entries().isEmpty()
                        ? "none"
                        : answer.start() + "+" + answer.length() + " " + answer.entries());
    }

    private static MinimalClient.Suggestions find(List<MinimalClient.PlayPacket> packets, int id)
            throws IOException, DataFormatException {
        for (MinimalClient.Suggestions answer : MinimalClient.suggestions(packets)) {
            if (answer.id() == id) {
                return answer;
            }
        }
        return null;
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
        return FixtureScript.named("command-events")
                .plugin(TestEnvironment.cmdevdrivePlugin())
                .awaitConsole("drive enabled", ".*cmdev-enabled.*")
                .console("nothingfromconsole", "cmdev-unknown .*nothingfromconsole")
                .console("swapconsole", "swapped: swapconsole")
                .console("evdispatch", "cmdev-dispatched 'swapdispatch a'")
                .client("commands", CommandEventDifferentialTest::drive)
                .collectConsole("cmdev-(unknown|suggest|dispatched) .*")
                .stop()
                .build();
    }

    @Test
    void unknownCommandsAndSuggestionsMatchPaper() throws Exception {
        Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        result.requireMatch();
        // Equal runs would also pass if nothing had fired.
        List<String> paper =
                result.reference().observations().stream()
                        .map(DifferentialRun.Observation::text)
                        .toList();
        assertThat(paper)
                .anyMatch(o -> o.contains("line='nothinghere abc'"))
                .anyMatch(o -> o.contains("line='nothingdispatched'"))
                .anyMatch(o -> o.contains("swapped: swapme now"))
                .anyMatch(o -> o.contains("[made-up]"))
                .anyMatch(o -> o.contains("'/msg E' -> none"))
                .anyMatch(o -> o.contains("[second, first]"))
                .anyMatch(o -> o.contains("[answered, added]"));
    }

    private static List<String> commandList(int port) throws Exception {
        try (PermissionBot bot = PermissionBot.join(port, BOT)) {
            var roots = bot.roots();
            List<String> observed = new ArrayList<>();
            for (String label : List.of("help", "tell", "me", "msg", "evmadeup")) {
                observed.add(label + " listed=" + roots.contains(label));
            }
            // Hiding is not a permission: both still run.
            observed.add("me -> " + bot.type("me waves"));
            observed.add("tell -> " + !bot.type("tell " + BOT + " hello").isEmpty());
            return observed;
        }
    }

    @Test
    void theCommandListEventsHideTheSameLabelsAsOnPaper() throws Exception {
        Result result =
                DifferentialRun.both(
                        FixtureScript.named("command-list")
                                .plugin(TestEnvironment.cmdevdrivePlugin())
                                .file("plugins/CmdEvDrive/commandlist", "on")
                                .awaitConsole("drive enabled", ".*cmdev-enabled.*")
                                .client("list", CommandEventDifferentialTest::commandList)
                                .collectConsole("cmdev-commandlist .*")
                                .stop()
                                .build());

        System.out.println(result.markdown());
        result.requireMatch();
        List<String> paper =
                result.reference().observations().stream()
                        .map(DifferentialRun.Observation::text)
                        .toList();
        assertThat(paper)
                .anyMatch(o -> o.contains("help listed=true"))
                .anyMatch(o -> o.contains("tell listed=false"))
                .anyMatch(o -> o.contains("me listed=false"))
                .anyMatch(o -> o.contains("evmadeup listed=false"))
                .anyMatch(o -> o.contains("cmdev-commandlist tree help=true"));
    }

    private static List<String> essentialsList(int port) throws Exception {
        try (PermissionBot bot = PermissionBot.join(port, BOT)) {
            var roots = bot.roots();
            List<String> observed = new ArrayList<>();
            for (String label :
                    List.of(
                            "help",
                            "me",
                            "msg",
                            "fly",
                            "gamemode",
                            "heal",
                            "home",
                            "trigger",
                            "teammsg")) {
                observed.add(label + " listed=" + roots.contains(label));
            }
            return observed;
        }
    }

    /** ADR-069: EssentialsX hides what a player who is no operator may not use. */
    @Test
    void essentialsHidesTheSameCommandsFromAPlayerAsOnPaper() throws Exception {
        Result result =
                DifferentialRun.both(
                        FixtureScript.named("command-list-essentials")
                                .plugin(TestEnvironment.essentialsPlugin())
                                .client("list", CommandEventDifferentialTest::essentialsList)
                                .stop()
                                .build());

        System.out.println(result.markdown());
        result.requireMatch();
        List<String> paper =
                result.reference().observations().stream()
                        .map(DifferentialRun.Observation::text)
                        .toList();
        // EssentialsX takes these names over and the player has no permission for them; a game
        // command it leaves alone stays.
        assertThat(paper)
                .anyMatch(o -> o.contains("trigger listed=true"))
                .anyMatch(o -> o.contains("heal listed=false"));
    }
}
