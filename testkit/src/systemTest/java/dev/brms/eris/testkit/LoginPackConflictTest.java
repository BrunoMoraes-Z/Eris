// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

/**
 * Opt-in (needs the test pack extraction of {@link TestPack}): the only mods of test pack whose
 * Mixins touch the login and kick classes the platform wraps, taken from the pack. Connectivity
 * (with its library Cupboard) injects into {@code
 * ServerCommonPacketListenerImpl#disconnect(DisconnectionDetails)}, the method the kick hook wraps,
 * and into the login listener's {@code tick} and {@code finishLoginAndWaitForClient}; Unrestricted
 * into the common listener's {@code send}. They run with the platform's Mixins, a plugin that
 * listens to the three events, under Mixin's strict verification: a client logs in, is kicked, and
 * every event reaches the plugin.
 */
class LoginPackConflictTest {

    private static final int PORT = TestEnvironment.PORT;
    private static final List<String> MODS = List.of("cupboard-", "connectivity-", "unrestricted-");

    @Test
    void packModsThatTouchTheSameClassesCoexistWithTheLoginAndKickWraps() throws Exception {
        Path packMods = TestPack.root().resolve("eris").resolve("mods");
        Assumptions.assumeTrue(Files.isDirectory(packMods), "no test pack mods directory");
        Path dir = Boots.prepared("loginconflict", LaunchMode.ERIS, false);
        Path mods = Files.createDirectories(dir.resolve("mods"));
        for (String prefix : MODS) {
            Path jar = find(packMods, prefix);
            Files.copy(jar, mods.resolve(jar.getFileName()));
        }
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        Files.copy(TestEnvironment.loginPlugin(), plugins.resolve("login.jar"));

        String reason;
        List<String> lines;
        int exit;
        try (ServerProcess server =
                ServerProcess.start(
                        Boots.launch(
                                dir, LaunchMode.ERIS, "loginconflict", MixinAuditTest.VERIFY))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            MinimalClient.JoinResult result = null;
            for (int attempt = 0; attempt < 20 && (result == null || !result.joined()); attempt++) {
                MinimalClient client = null;
                try {
                    client = MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(20));
                    result = client.join("127.0.0.1", PORT, "Plain");
                    if (result.joined()) {
                        server.command(
                                "kick Plain",
                                line -> line.contains("Kicked Plain"),
                                Duration.ofSeconds(30));
                        reason = client.awaitDisconnect(Duration.ofSeconds(30));
                        assertThat(reason).isEqualTo("<multiplayer.disconnect.kicked>");
                    }
                } catch (IOException e) {
                    Thread.sleep(250);
                } finally {
                    if (client != null) {
                        client.close();
                    }
                }
            }
            assertThat(result).isNotNull();
            assertThat(result.joined()).as(result.disconnectReason()).isTrue();
            exit = server.stop(Boots.STOP_TIMEOUT);
            lines = server.lines();
        }
        assertThat(exit).isZero();
        assertThat(lines)
                .anyMatch(l -> l.contains("login: pre Plain main=false"))
                .anyMatch(l -> l.contains("login: login Plain main=true"))
                .anyMatch(l -> l.contains("login: kick Plain main=true cause=KICK_COMMAND"));
        assertThat(
                        LogParser.parse(lines).stream()
                                .filter(LogEntry::isWarnOrWorse)
                                .map(LogNormalizer::key)
                                // Connectivity's own refmap warning also appears on official
                                // NeoForge; what matters is any message about the platform.
                                .filter(key ->
                                        key.contains("dev.brms.eris")
                                                || key.contains("ListenerImplMixin")))
                .as("warnings or errors about the platform's Mixins")
                .isEmpty();
    }

    private static Path find(Path directory, String prefix) throws IOException {
        try (Stream<Path> files = Files.list(directory)) {
            return files.filter(p -> p.getFileName().toString().startsWith(prefix))
                    .findFirst()
                    .orElseThrow(
                            () -> new IllegalStateException("no " + prefix + "* in " + directory));
        }
    }
}
