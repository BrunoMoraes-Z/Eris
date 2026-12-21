// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.JoinResult;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * ADR-030, no-plugin parity of player movement. A real client (the minimal client, with movement
 * packets) walks the same path on official NeoForge and on Eris with no plugin: the movement Mixins
 * are installed but the hook is off, so the server must accept every step exactly as official
 * NeoForge does (no position packet sent back) and the logs must not differ (no new WARN or ERROR
 * such as "moved wrongly" or "moved too quickly", no extra line).
 *
 * <p>The world is flat with a fixed seed, so a step is never refused by the terrain.
 */
class MovementParityTest {

    private static final int PORT = TestEnvironment.PORT;

    /** What one boot observed. */
    private record Walked(Boots.Boot boot, List<Integer> corrections, int positionPackets) {}

    private static Walked walk(LaunchMode mode, String name) throws Exception {
        Path dir =
                TestEnvironment.newServer(
                        name,
                        Map.of(
                                "level-type",
                                "minecraft\\:flat",
                                "generate-structures",
                                "false",
                                "spawn-monsters",
                                "false",
                                "difficulty",
                                "peaceful"));
        TestEnvironment.warmUp(dir, mode, Boots.READY_TIMEOUT);
        try (ServerProcess server = ServerProcess.start(Boots.launch(dir, mode, name, List.of()))) {
            Duration bootTime = server.awaitDone(Boots.READY_TIMEOUT);
            List<Integer> corrections = new java.util.ArrayList<>();
            int positionPackets = -1;
            java.io.IOException last = null;
            for (int attempt = 0; attempt < 20; attempt++) {
                try (MinimalClient client =
                        MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(20))) {
                    JoinResult result = client.join("127.0.0.1", PORT, "ErisBot");
                    assertThat(result.joined()).as(mode + " join: " + result.trace()).isTrue();
                    client.idle(Duration.ofSeconds(3));
                    MinimalClient.Position start = client.position();
                    assertThat(start).as("the server placed the player").isNotNull();
                    // An L-shaped path of 10-block legs, then back: a few hundred packets.
                    corrections.add(client.walkTo(start.x() + 10, start.z()));
                    corrections.add(client.walkTo(start.x() + 10, start.z() + 10));
                    corrections.add(client.walkTo(start.x(), start.z() + 10));
                    corrections.add(client.walkTo(start.x(), start.z()));
                    positionPackets = client.positionPackets();
                    break;
                } catch (java.io.IOException e) {
                    last = e;
                    corrections.clear();
                    Thread.sleep(250);
                }
            }
            if (corrections.isEmpty()) {
                throw last;
            }
            int exit = server.stop(Boots.STOP_TIMEOUT);
            // Two things differ between two boots of the same world, on official NeoForge too:
            // the client's ephemeral port and the random spot around the spawn point.
            List<String> lines =
                    server.lines().stream()
                            .map(line ->
                                    line.replaceAll(
                                                    "\\[/127\\.0\\.0\\.1:\\d+\\]",
                                                    "[/127.0.0.1:PORT]")
                                            .replaceAll(
                                                    "(logged in with entity id \\d+ at ).*",
                                                    "$1(SPAWN)"))
                            .toList();
            Boots.Boot boot =
                    new Boots.Boot(mode, lines, LogParser.parse(lines), exit, bootTime, List.of());
            return new Walked(boot, corrections, positionPackets);
        }
    }

    @Test
    void walkingIsAcceptedAndLoggedLikeOfficialNeoForge() throws Exception {
        Walked official = walk(LaunchMode.OFFICIAL, "move-official");
        Walked eris = walk(LaunchMode.ERIS, "move-eris");

        System.out.println(
                "[movement parity] corrections per leg: official "
                        + official.corrections()
                        + " eris "
                        + eris.corrections()
                        + "; position packets: official "
                        + official.positionPackets()
                        + " eris "
                        + eris.positionPackets());
        assertThat(official.boot().exitCode()).isZero();
        assertThat(eris.boot().exitCode()).isZero();
        assertThat(eris.corrections())
                .as("position packets the server sent back while walking")
                .isEqualTo(official.corrections());
        assertThat(eris.positionPackets()).isEqualTo(official.positionPackets());

        ParityComparison comparison =
                ParityComparison.compare(official.boot().entries(), eris.boot().entries(), true);
        assertThat(comparison.newProblems()).as("new WARN/ERROR while a player walks").isEmpty();
        assertThat(comparison.extra()).as("extra lines").isEmpty();
        assertThat(comparison.missing()).as("missing lines").isEmpty();
    }
}
