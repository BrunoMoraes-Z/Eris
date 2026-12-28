// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.zip.DataFormatException;
import org.junit.jupiter.api.Test;

/**
 * {@code PlayerLocaleChangeEvent}, {@code AsyncTabCompleteEvent} and {@code Server#selectEntities}
 * on Paper build 133 and on Eris, driven by a client that is not an operator.
 */
class ClientEventsDifferentialTest {

    private static final String BOT = "ErisBot";
    private static final Duration ANSWER = Duration.ofMillis(1500);

    /** The id of {@code command_suggestions} in protocol 767. */
    private static final int SUGGESTIONS_PACKET = 0x10;

    private static List<String> drive(int port) throws Exception {
        List<String> observed = new ArrayList<>();
        try (MinimalClient client = join(port)) {
            client.collectPackets(Duration.ofSeconds(5));
            // Locale: a change, the same language again, and a change back.
            for (String code : List.of("pt_br", "pt_br", "en_us", "x_y_z_w")) {
                client.sendClientInformation(code);
                client.collectPackets(ANSWER);
            }
            int id = 1;
            for (String line :
                    List.of(
                            "/cd answer ",
                            "/cd strings al",
                            "/cd empty ",
                            "/cd cancel ",
                            "/cd both ",
                            "/cd later ",
                            "/cd other ",
                            "/gamemode ")) {
                client.requestSuggestions(id, line);
                observed.add("'" + line + "' -> " + answer(client, id));
                id++;
            }
            for (String selector :
                    List.of(
                            "sel @a",
                            "sel @p",
                            "sel @s",
                            "sel " + BOT,
                            "sel @e[tag=cd]",
                            "sel @e[tag=cd,sort=nearest,limit=1]",
                            "sel Nobody",
                            "sel @a extra",
                            "sel @q",
                            "sel @e[type=nothing]")) {
                client.sendChatCommand(selector);
                client.collectPackets(ANSWER);
            }
        }
        return observed;
    }

    /** The answer to request {@code id}, tooltips included (the whole packet), or none. */
    private static String answer(MinimalClient client, int id)
            throws IOException, DataFormatException {
        List<String> answers = new ArrayList<>();
        for (MinimalClient.PlayPacket packet : client.collectPackets(ANSWER)) {
            if (packet.id() != SUGGESTIONS_PACKET) {
                continue;
            }
            for (MinimalClient.Suggestions suggestions :
                    MinimalClient.suggestions(List.of(packet))) {
                if (suggestions.id() == id && !suggestions.entries().isEmpty()) {
                    answers.add(
                            suggestions.start()
                                    + "+"
                                    + suggestions.length()
                                    + " "
                                    + suggestions.entries()
                                    + " "
                                    + HexFormat.of().formatHex(packet.data()));
                }
            }
        }
        return answers.isEmpty() ? "none" : String.join(" | ", answers);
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
        return FixtureScript.named("client-events")
                .plugin(TestEnvironment.clientdrivePlugin())
                .awaitConsole("drive enabled", ".*clientdrive: enabled.*")
                .console("forceload add 0 0", ".*(force|already).*")
                .console(
                        "summon minecraft:pig 1 200 1 {NoAI:1b,NoGravity:1b,CustomName:'\"near\"',Tags:[\"cd\"]}",
                        ".*Summoned new near.*")
                .console(
                        "summon minecraft:pig 9 200 9 {NoAI:1b,NoGravity:1b,CustomName:'\"far\"',Tags:[\"cd\"]}",
                        ".*Summoned new far.*")
                // The forced chunk may still be loading: wait until the summoned pigs are
                // selectable.
                .consoleUntil("sel @e[tag=cd]", ".*far, PIG:near.*", ".*clientdrive: sel .*")
                .console("sel @a", ".*clientdrive: sel .*'@a' .*")
                .client("client", ClientEventsDifferentialTest::drive)
                .collectConsole("clientdrive: (locale|async|sync|sel ErisBot) ")
                .stop()
                .build();
    }

    private static List<String> texts(DifferentialRun.Observed side) {
        // Paper and the game name the dimension differently in the forceload answer.
        return side.observations().stream()
                .map(DifferentialRun.Observation::text)
                .filter(text -> !text.startsWith("command forceload"))
                .toList();
    }

    @Test
    void localeCompletionAndSelectorsAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(script());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        List<String> paper = texts(result.reference());
        List<String> onEris = texts(result.eris());
        assertThat(onEris).containsExactlyElementsOf(paper);
        // Equal runs would also pass if nothing happened.
        for (DifferentialRun.Observed side : List.of(result.reference(), result.eris())) {
            List<String> rows = texts(side);
            assertThat(rows)
                    .as("%s", side.target())
                    .anyMatch(row -> row.contains("locale ErisBot new=pt_br"))
                    .anyMatch(row -> row.contains("'/cd answer ' -> ") && row.contains("alpha"))
                    .anyMatch(row -> row.contains("'/cd cancel ' -> none"))
                    .anyMatch(row -> row.contains("async '/cd answer ' async=true primary=false"))
                    .anyMatch(row -> row.contains("'@e[tag=cd]' [PIG:far, PIG:near]"))
                    .anyMatch(row -> row.contains("sel ErisBot '@s' [PLAYER:ErisBot]"))
                    .anyMatch(row -> row.contains("Spurious trailing data"));
        }
    }

    /**
     * A real plugin that answers completions from {@code AsyncTabCompleteEvent} once it fires:
     * SkinsRestorer (Cloud).
     */
    private static List<String> drivePlugins(int port) throws Exception {
        List<String> observed = new ArrayList<>();
        try (MinimalClient client = join(port)) {
            client.collectPackets(Duration.ofSeconds(5));
            int id = 1;
            for (String line : List.of("/skin ", "/skin se", "/skin set ")) {
                client.requestSuggestions(id, line);
                String answer = answer(client, id);
                // The words only: the two servers need not encode the same answer alike.
                int packet = answer.lastIndexOf(' ');
                observed.add(
                        "'" + line + "' -> " + (packet < 0 ? answer : answer.substring(0, packet)));
                id++;
            }
        }
        return observed;
    }

    static FixtureScript pluginScript() {
        return SkinsRestorerDifferentialTest.base("client-events-plugins")
                .console("op " + BOT, ".*ErisBot.*")
                .client("plugins", ClientEventsDifferentialTest::drivePlugins)
                .stop()
                .build();
    }

    @Test
    void skinsRestorerCompletesAlikeOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(pluginScript());

        System.out.println(result.markdown());
        assertThat(result.failures()).isEmpty();
        assertThat(texts(result.eris())).containsExactlyElementsOf(texts(result.reference()));
        assertThat(texts(result.eris())).anyMatch(row -> row.startsWith("plugins: '/skin ' -> 6"));
    }
}
