// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.JoinResult;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

/**
 * Mod machines next to real WorldGuard and EssentialsX (ADR-040), until plugins are asked about
 * them: a machine with a shared identity hurts in a region what it always hurt there, and neither
 * an owned machine's hit nor its command takes the owner's place in EssentialsX.
 */
class MachineActorPluginsTest {

    private static final String PREFIX = "machine-probe: ";

    @Test
    void machinesChangeNothingForProtectionAndEssentials() throws Exception {
        Path dir = Boots.prepared("machine-plugins", LaunchMode.ERIS, false);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        for (Path jar :
                List.of(
                        TestEnvironment.nmsGrantedPlugin(),
                        TestEnvironment.worldEditPlugin(),
                        TestEnvironment.worldGuardPlugin(),
                        TestEnvironment.essentialsPlugin())) {
            Files.copy(jar, plugins.resolve(jar.getFileName()));
        }
        ErisTomlFixture.grantNms(dir, "NmsGranted");
        Path world = Files.createDirectories(plugins.resolve("WorldGuard/worlds/world"));
        Files.writeString(
                world.resolve("regions.yml"),
                """
                regions:
                  farm:
                    type: cuboid
                    min: {x: 0, y: 0, z: 0}
                    max: {x: 15, y: 319, z: 15}
                    priority: 0
                    flags: {}
                    owners: {}
                    members: {}
                """);

        List<String> log;
        try (ServerProcess server =
                ServerProcess.start(
                        Boots.launch(dir, LaunchMode.ERIS, "machine-plugins", List.of()))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            try (MinimalClient client =
                    MinimalClient.connect(
                            "127.0.0.1", TestEnvironment.PORT, Duration.ofSeconds(20))) {
                JoinResult result = client.join("127.0.0.1", TestEnvironment.PORT, "MachineOwner");
                assertThat(result.joined()).as(result.disconnectReason()).isTrue();
                client.collectChat(List.of("machine-probe-done"), Duration.ofSeconds(60));
            }
            server.stop(Boots.STOP_TIMEOUT);
            log = server.lines();
        }

        Map<String, String> seen = new LinkedHashMap<>();
        for (String line : log) {
            int at = line.indexOf(PREFIX);
            if (at >= 0) {
                String[] pair = line.substring(at + PREFIX.length()).strip().split("=", 2);
                seen.put(pair[0], pair[1]);
            }
        }
        // As on main before machines: WorldGuard lets a fake player with a name in brackets act.
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("region-cow-if", "true");
        expected.put("region-cow-minecraft", "true");
        expected.put("region-zombie-if", "true");
        expected.put("open-cow-if", "true");
        expected.put("region-boat-if", "true/removed=false");
        expected.put("region-item-frame-if", "true/removed=true");
        expected.put("region-armor-stand-if", "true/removed=false");
        expected.put("essentials-start", "true");
        expected.put("owned-open-cow", "true");
        expected.put("essentials-after-owned-hit", "true");
        expected.put("essentials-after-owned-command", "true");
        expected.put("done", "true");
        assertThat(seen).containsExactlyEntriesOf(expected);
        // The command did run: its line is the one Eris writes for a mod block.
        assertThat(log).anyMatch(line -> line.contains("Mod block ran a command: /ping | "));
    }

    /**
     * With the machine switch on: plugin commands run for an operator's machine only, and no
     * command a machine runs takes the online owner's place in EssentialsX (ADR-040 section 6).
     */
    @Test
    void onlyAnOperatorsMachineRunsPluginCommands() throws Exception {
        Path dir = Boots.prepared("machine-sender", LaunchMode.ERIS, false);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        for (Path jar :
                List.of(
                        TestEnvironment.nmsGrantedPlugin(),
                        TestEnvironment.worldEditPlugin(),
                        TestEnvironment.essentialsPlugin(),
                        TestEnvironment.luckPermsPlugin())) {
            Files.copy(jar, plugins.resolve(jar.getFileName()));
        }
        LuckPermsDifferentialTest.seedLibraries(dir);
        ErisTomlFixture.grantNms(dir, "NmsGranted");

        List<String> log;
        try (ServerProcess server =
                ServerProcess.start(
                        Boots.launch(dir, LaunchMode.ERIS, "machine-sender", List.of()))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            try (MinimalClient client =
                    MinimalClient.connect(
                            "127.0.0.1", TestEnvironment.PORT, Duration.ofSeconds(20))) {
                JoinResult result = client.join("127.0.0.1", TestEnvironment.PORT, "SenderOwner");
                assertThat(result.joined()).as(result.disconnectReason()).isTrue();
                client.collectChat(List.of("machine-sender-done"), Duration.ofSeconds(90));
            }
            server.stop(Boots.STOP_TIMEOUT);
            log = server.lines();
        }

        Map<String, String> seen = seen(log, "machine-sender: ");
        String start = seen.get("start-balance");
        assertThat(start).as(String.valueOf(seen)).isNotNull();
        Map<String, String> expected = new LinkedHashMap<>();
        expected.put("start-balance", start);
        expected.put("start-essentials-keeps", "true");
        // A non-operator's machine, level 2 like a sign's, and a shared one: nothing happened.
        expected.put("other-essentials-keeps-at-once", "true");
        expected.put("other-balance", start);
        expected.put("other-block", "air");
        expected.put("other-node", "false");
        expected.put("other-essentials-keeps", "true");
        expected.put("op-essentials-keeps-at-once", "true");
        expected.put(
                "op-balance", new BigDecimal(start).add(BigDecimal.valueOf(100)).toPlainString());
        expected.put("op-block", "glass");
        expected.put("op-node", "true");
        expected.put("op-essentials-keeps", "true");
        expected.put("done", "true");
        assertThat(seen).containsExactlyEntriesOf(expected);
        // Refused commands do not exist for the machine, so only the operator's are logged.
        assertThat(log)
                .filteredOn(line -> line.contains("Mod block ran a command: /eco give "))
                .singleElement()
                .asString()
                .contains("| SenderOwner (");
    }

    private static Map<String, String> seen(List<String> log, String prefix) {
        Map<String, String> seen = new LinkedHashMap<>();
        for (String line : log) {
            int at = line.indexOf(prefix);
            if (at >= 0) {
                String[] pair = line.substring(at + prefix.length()).strip().split("=", 2);
                seen.put(pair[0], pair[1]);
            }
        }
        return seen;
    }
}
