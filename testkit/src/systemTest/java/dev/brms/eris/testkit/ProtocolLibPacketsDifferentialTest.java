// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Observed;
import dev.brms.eris.testkit.DifferentialRun.Result;
import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/**
 * ADR-018 T1 and T2, differential against Paper build 133: a plugin with ProtocolLib 5.3.0
 * listeners on {@code SYSTEM_CHAT} and {@code PLAYER_INFO} (fixture {@code plibprobe}).
 *
 * <p>T1 (mode {@code observe}): the plugin counts the packets it saw and the client counts the ones
 * it received; the two must agree on each server, and the two servers must agree with each other.
 * T2 (mode {@code rewrite}): the plugin rewrites the text of one chat message and the tab-list
 * display name of every entry, and the client must read the rewritten values on both servers.
 * {@link MinimalClient} parses system chat (0x6C) and player info update (0x3E).
 */
class ProtocolLibPacketsDifferentialTest {

    private static final Pattern COUNTS = Pattern.compile("counts chat=(\\d+) info=(\\d+)");

    static FixtureScript script(String name, String mode) {
        return PlibSupport.script(name, true, List.of(), TestEnvironment.plibProbePlugin())
                .file("plugins/PlibProbe/config.yml", "mode: " + mode + "\n")
                .awaitConsole("probe enabled", "plibprobe: enabled mode=" + mode)
                .client("client", ProtocolLibPacketsDifferentialTest::client)
                .awaitConsole("server counts", "plibprobe: counts chat=\\d+ info=\\d+ shapes=.*")
                .stop()
                .build();
    }

    /** What the client received up to and including the marker message. */
    private static List<String> client(int port) throws Exception {
        List<String> out = new ArrayList<>();
        try (MinimalClient client = PlibSupport.connect(port, "PlibBot")) {
            List<MinimalClient.PlayPacket> packets = client.collectPackets(Duration.ofSeconds(8));
            int chats = 0;
            int infos = 0;
            List<String> texts = new ArrayList<>();
            List<String> entries = new ArrayList<>();
            boolean marker = false;
            for (MinimalClient.PlayPacket packet : packets) {
                if (packet.id() == 0x6C) {
                    chats++;
                    String text =
                            NbtText.read(
                                    new DataInputStream(new ByteArrayInputStream(packet.data())));
                    if (text.contains("plibprobe")) {
                        texts.add(text);
                    }
                    if (text.contains("plibprobe-end")) {
                        marker = true;
                        break;
                    }
                } else if (packet.id() == PlayerInfoPackets.INFO_UPDATE) {
                    infos++;
                    for (PlayerInfoPackets.Entry entry : PlayerInfoPackets.update(packet.data())) {
                        entries.add(
                                (entry.name() == null ? "(update)" : entry.name())
                                        + " display="
                                        + (entry.displayName() == null
                                                ? "none"
                                                : entry.displayName()));
                    }
                }
            }
            out.add("marker seen=" + marker);
            out.add("counts chat=" + chats + " info=" + infos);
            texts.forEach(text -> out.add("text " + text));
            entries.stream().sorted().forEach(entry -> out.add("entry " + entry));
        }
        return out;
    }

    private static int[] counts(String line) {
        Matcher matcher = COUNTS.matcher(line);
        assertThat(matcher.find()).as(line).isTrue();
        return new int[] {Integer.parseInt(matcher.group(1)), Integer.parseInt(matcher.group(2))};
    }

    /** The plugin's own count and the client's must agree, on one server. */
    private static void requireCountsAgree(Observed run) {
        String server = PlibSupport.observation(run, "console: plibprobe: counts");
        String client = PlibSupport.observation(run, "client: counts");
        assertThat(server).as(run.target() + " server counts").startsWith(" chat=");
        assertThat(PlibSupport.observation(run, "client: marker seen=")).isEqualTo("true");
        assertThat(counts("counts" + server))
                .as(run.target() + ": plugin saw " + server + ", client received " + client)
                .isEqualTo(counts("counts" + client));
    }

    /**
     * The one difference between the servers, and it is NeoForge's, not ProtocolLib's (see {@link
     * #officialNeoForgeSendsTheSameTabListPacketsAsErisWithProtocolLib}): vanilla's {@code
     * PlayerList#placeNewPlayer} sends the joining player a second, empty {@code Player Info
     * Update} (the other players, of whom there are none), which Paper's join does not send. So
     * Eris counts one more PLAYER_INFO packet, both on the wire and in the listener, and its
     * listener sees an extra shape with no entry. Every other step must be equal.
     */
    private static void requireOnlyTheKnownTabListDifference(Result result) {
        assertThat(result.failures()).isEmpty();
        List<DifferentialRun.Observation> paper = result.reference().observations();
        List<DifferentialRun.Observation> eris = result.eris().observations();
        assertThat(eris).hasSameSizeAs(paper);
        int different = 0;
        for (int i = 0; i < paper.size(); i++) {
            String expected = paper.get(i).text();
            String actual = eris.get(i).text();
            if (expected.equals(actual)) {
                continue;
            }
            different++;
            Matcher counts = COUNTS_LINE.matcher(expected);
            assertThat(counts.find())
                    .as(
                            "unexpected difference at step "
                                    + (i + 1)
                                    + ": "
                                    + expected
                                    + " vs "
                                    + actual)
                    .isTrue();
            String info = counts.group(2);
            String bumped = Integer.toString(Integer.parseInt(info) + 1);
            String shapes = counts.group(3);
            String withEmpty =
                    shapes == null
                            ? null
                            : "[" + shapes.replaceAll("x1\\z", "x0") + ", " + shapes + "]";
            String want =
                    expected.replace("info=" + info, "info=" + bumped)
                            .replace(
                                    shapes == null ? "" : "shapes=[" + shapes + "]",
                                    withEmpty == null ? "" : "shapes=" + withEmpty);
            assertThat(actual)
                    .as("step " + (i + 1) + ", Eris versus Paper plus the empty update")
                    .isEqualTo(want);
        }
        assertThat(different).as("the counts of the client and of the plugin").isEqualTo(2);
    }

    private static final Pattern COUNTS_LINE =
            Pattern.compile("counts chat=(\\d+) info=(\\d+)(?: shapes=\\[(.*)\\])?$");

    /** No ERROR on Eris beyond Paper's own (known gap G2 removed, see PlibSupport). */
    private static void requireNoNewErrors(String script) throws java.io.IOException {
        List<String> paper = PlibSupport.errorLines("diff-" + script + "-paper");
        List<String> eris = PlibSupport.errorLines("diff-" + script + "-eris");
        assertThat(eris).as("Eris ERROR lines; Paper logged " + paper).hasSameSizeAs(paper);
    }

    @Test
    void t1ObservedPacketsMatchWhatTheClientReceivedAndPaper() throws Exception {
        Result result = DifferentialRun.both(script("plib-t1-observe", "observe"));
        System.out.println(result.markdown());
        requireOnlyTheKnownTabListDifference(result);
        requireCountsAgree(result.reference());
        requireCountsAgree(result.eris());
        requireNoNewErrors("plib-t1-observe");
        // Never zero: the listener really ran on both servers.
        assertThat(
                        counts(
                                "counts"
                                        + PlibSupport.observation(
                                                result.eris(), "console: plibprobe: counts"))[1])
                .isGreaterThan(0);
        assertThat(
                        counts(
                                "counts"
                                        + PlibSupport.observation(
                                                result.eris(), "console: plibprobe: counts"))[0])
                .isGreaterThan(1);
    }

    @Test
    void t2RewrittenValuesReachTheClientAsOnPaper() throws Exception {
        Result result = DifferentialRun.both(script("plib-t2-rewrite", "rewrite"));
        System.out.println(result.markdown());
        requireOnlyTheKnownTabListDifference(result);
        for (Observed run : List.of(result.reference(), result.eris())) {
            requireCountsAgree(run);
            List<String> lines =
                    run.observations().stream().map(DifferentialRun.Observation::text).toList();
            assertThat(lines)
                    .as(run.target() + ": the rewritten chat text")
                    .contains("client: text plibprobe-REWRITTEN");
            assertThat(lines)
                    .as(run.target() + ": the original chat text is gone")
                    .noneMatch(line -> line.contains("plibprobe-hello"));
            assertThat(lines)
                    .as(run.target() + ": the rewritten display name")
                    .contains("client: entry PlibBot display=plib-tab-PlibBot");
        }
        requireNoNewErrors("plib-t2-rewrite");
    }

    /** What a client counts of PLAYER_INFO updates in the first seconds after the join. */
    private static String tabPackets(Path dir, LaunchMode mode, String name) throws Exception {
        try (ServerProcess server = ServerProcess.start(Boots.launch(dir, mode, name, List.of()))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            String counted;
            try (MinimalClient client = PlibSupport.connect(TestEnvironment.PORT, "PlibBot")) {
                int updates = 0;
                int entries = 0;
                for (MinimalClient.PlayPacket packet :
                        client.collectPackets(Duration.ofSeconds(5))) {
                    if (packet.id() == PlayerInfoPackets.INFO_UPDATE) {
                        updates++;
                        entries += PlayerInfoPackets.update(packet.data()).size();
                    }
                }
                counted = "updates=" + updates + " entries=" + entries;
            }
            server.stop(Boots.STOP_TIMEOUT);
            return counted;
        }
    }

    @Test
    void officialNeoForgeSendsTheSameTabListPacketsAsErisWithProtocolLib() throws Exception {
        String official =
                tabPackets(
                        Boots.prepared("plib-t1-official", LaunchMode.OFFICIAL, false),
                        LaunchMode.OFFICIAL,
                        "plib-t1-official");
        String eris =
                tabPackets(
                        Boots.prepared("plib-t1-eris", LaunchMode.ERIS, false),
                        LaunchMode.ERIS,
                        "plib-t1-eris");
        Path withPlib = Boots.prepared("plib-t1-erisplib", LaunchMode.ERIS, false);
        Path plugins = java.nio.file.Files.createDirectories(withPlib.resolve("plugins"));
        java.nio.file.Files.copy(
                TestEnvironment.protocolLibPlugin(), plugins.resolve("ProtocolLib.jar"));
        java.nio.file.Files.createDirectories(plugins.resolve("ProtocolLib"));
        java.nio.file.Files.writeString(
                plugins.resolve("ProtocolLib/config.yml"), PlibSupport.PLIB_CONFIG);
        ErisTomlFixture.grantNms(withPlib, "ProtocolLib");
        // The probe in observe mode (prewarm on, see ProtocolLibFirstJoinTest for why a bare
        // ProtocolLib is not used) puts a listener on this very packet.
        java.nio.file.Files.copy(
                TestEnvironment.plibProbePlugin(), plugins.resolve("plibprobe.jar"));
        java.nio.file.Files.createDirectories(plugins.resolve("PlibProbe"));
        java.nio.file.Files.writeString(plugins.resolve("PlibProbe/config.yml"), "mode: observe\n");
        String erisPlib = tabPackets(withPlib, LaunchMode.ERIS, "plib-t1-erisplib");
        System.out.println(
                "T1 tab packets: official NeoForge "
                        + official
                        + " | Eris "
                        + eris
                        + " | Eris + ProtocolLib + listener "
                        + erisPlib);
        assertThat(official).isEqualTo("updates=2 entries=1");
        assertThat(eris).isEqualTo(official);
        assertThat(erisPlib).isEqualTo(official);
    }
}
