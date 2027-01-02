// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.JoinResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * ADR-012: a command registered through {@code getServer().getClass().getDeclaredField(
 * "commandMap")} runs, completes and is in the client's command tree, with the CraftBukkit facade
 * off and on. The facade is turned on by another plugin's grant; the registering plugin has none.
 */
class CommandMapFieldTest {

    private static final Duration ANSWER = Duration.ofSeconds(3);

    @Test
    void theFieldWorksWithoutTheFacade() throws Exception {
        run("cmdmap-plain", false, "ErisServer");
    }

    @Test
    void theFieldWorksWithTheFacade() throws Exception {
        run("cmdmap-facade", true, "CraftServer");
    }

    private void run(String name, boolean facade, String serverClass) throws Exception {
        Path dir = Boots.prepared(name, LaunchMode.ERIS, false);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        Files.copy(TestEnvironment.cmdmapdrivePlugin(), plugins.resolve("cmdmapdrive.jar"));
        if (facade) {
            Files.copy(TestEnvironment.nmsGrantedPlugin(), plugins.resolve("nms-granted.jar"));
            ErisTomlFixture.grantNms(dir, "NmsGranted");
        }

        List<String> log;
        List<MinimalClient.PlayPacket> joined;
        List<MinimalClient.PlayPacket> answers;
        try (ServerProcess server =
                ServerProcess.start(Boots.launch(dir, LaunchMode.ERIS, name, List.of()))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            try (MinimalClient client =
                    MinimalClient.connect(
                            "127.0.0.1", TestEnvironment.PORT, Duration.ofSeconds(20))) {
                JoinResult result = client.join("127.0.0.1", TestEnvironment.PORT, "MapBot");
                assertThat(result.joined()).as(result.disconnectReason()).isTrue();
                joined = new ArrayList<>(client.collectPackets(ANSWER));
                client.requestSuggestions(1, "/cmdmapfield ");
                answers = new ArrayList<>(client.collectPackets(ANSWER));
                client.sendChatCommand("cmdmapfield x y");
                answers.addAll(client.collectPackets(ANSWER));
            }
            assertThat(server.stop(Boots.STOP_TIMEOUT)).isZero();
            log = server.lines();
        }

        assertThat(log)
                .anyMatch(l ->
                        l.contains(
                                "cmdmap server="
                                        + serverClass
                                        + " same=true known=true inherited=true"));
        assertThat(MinimalClient.commandRoots(joined)).contains("cmdmapfield");
        assertThat(MinimalClient.suggestions(answers))
                .anyMatch(s -> s.entries().equals(List.of("alpha", "beta")));
        assertThat(MinimalClient.systemChat(answers))
                .anyMatch(line -> line.contains("cmdmap-ran x,y"));
    }
}
