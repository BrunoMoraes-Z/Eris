// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.MinimalClient.JoinResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Track N1 on a real dedicated server (ADR-012, ADR-013): a plugin the admin granted NMS access
 * casts a joining player to {@code CraftPlayer}, reads its {@code ServerPlayer} and the dedicated
 * server; the same code under another name, not granted, gets a clear error. Neither run may log a
 * new WARN or ERROR, and the server must stop with exit code 0.
 */
class NmsFacadeTest {

    private static final int PORT = TestEnvironment.PORT;

    @Test
    void grantedPluginReadsServerPlayerAndUngrantedGetsAClearError() throws Exception {
        Path dir = Boots.prepared("nms", LaunchMode.ERIS, false);
        Path plugins = Files.createDirectories(dir.resolve("plugins"));
        Files.copy(TestEnvironment.nmsGrantedPlugin(), plugins.resolve("nms-granted.jar"));
        Files.copy(TestEnvironment.nmsUngrantedPlugin(), plugins.resolve("nms-ungranted.jar"));
        ErisTomlFixture.grantNms(dir, "NmsGranted");
        // The fixture would be scan-granted in auto mode (ADR-036); this test needs the denial.
        ErisTomlFixture.denyNms(dir, "NmsUngranted");

        List<String> chat;
        List<String> lpChat;
        List<String> log;
        int exit;
        try (ServerProcess server =
                ServerProcess.start(Boots.launch(dir, LaunchMode.ERIS, "nms", List.of()))) {
            server.awaitDone(Boots.READY_TIMEOUT);
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(20))) {
                JoinResult result = client.join("127.0.0.1", PORT, "NmsBot");
                assertThat(result.joined()).as(result.disconnectReason()).isTrue();
                chat =
                        client.collectChat(
                                List.of("nms[NmsGranted]", "nms[NmsUngranted]"),
                                Duration.ofSeconds(20));
            }
            // The LuckPerms flow: data loaded at pre-login (off the main thread), the permissible
            // injected at login, and the same Player object (with that permissible) at join.
            try (MinimalClient client =
                    MinimalClient.connect("127.0.0.1", PORT, Duration.ofSeconds(20))) {
                JoinResult result = client.join("127.0.0.1", PORT, "LpBot");
                assertThat(result.joined()).as(result.disconnectReason()).isTrue();
                lpChat =
                        client.collectChat(
                                List.of("nms[NmsGranted]", "nms[NmsUngranted]"),
                                Duration.ofSeconds(20));
            }
            exit = server.stop(Boots.STOP_TIMEOUT);
            log = server.lines();
        }

        String granted =
                chat.stream().filter(c -> c.contains("nms[NmsGranted]")).findFirst().orElseThrow();
        String ungranted =
                chat.stream()
                        .filter(c -> c.contains("nms[NmsUngranted]"))
                        .findFirst()
                        .orElseThrow();
        assertThat(granted)
                .contains("cast=ok")
                .contains("field=NmsBot/true/0")
                .contains("guava=size0")
                .contains("brigadier=ok")
                // A dedicated server: getServer() and getHandle() work as on Paper.
                .contains("server=DedicatedServer/DedicatedPlayerList")
                .contains("perm=PermissibleBase/false/true/false/true")
                // CraftBlockStates answers a CraftBlockState for a chest, a sign and a barrel, each
                // still its Bukkit type (ADR-022 Amendment E).
                .contains("states=chest:C-LIH,sign:-S-WH,barrel:--LH")
                // The facade keeps the Bukkit interfaces of the entity shape (ADR-025 decision 3,
                // ADR-036 item 7): A Animals, M Monster, T Tameable, C Creature, B Mob, P
                // Projectile, L CraftLivingEntity, H working getHandle, S one wrapper per entity.
                .contains(
                        "shapes=cow:A--CB-LHS,zombie:-M-CB-LHS,wolf:A-TCB-LHS,"
                                + "villager:---CB-LHS,slime:----B-LHS,arrow:-----P-HS")
                // ADR-049: the facade's stacks are views of the game's stack objects.
                .contains("views=true/true/true/true/true/true/true/true/true");
        // getContents() of 41 plain and 41 named stacks, one getType + getAmount, and the two with
        // setAmount.
        String budget = granted.replaceAll(".* budget=(\\S+).*", "$1");
        System.out.println("ADR-049 budget on the platform, bytes: " + budget);
        assertThat(budget).matches("\\d+,\\d+,\\d+,\\d+");
        String[] bytes = budget.split(",");
        assertThat(Long.parseLong(bytes[0])).as("41 plain stacks").isLessThanOrEqualTo(6656L);
        assertThat(Long.parseLong(bytes[1])).as("41 named stacks").isLessThanOrEqualTo(6656L);
        assertThat(Long.parseLong(bytes[2])).as("type and amount").isLessThanOrEqualTo(96L);
        assertThat(Long.parseLong(bytes[3])).as("with setAmount").isLessThanOrEqualTo(192L);
        assertThat(ungranted)
                .contains("ERR(NoClassDefFoundError")
                .contains("plugin NmsUngranted has no NMS access")
                .contains("nms-plugins")
                .contains("eris.toml")
                .doesNotContain("=ok");
        String lpGranted =
                lpChat.stream()
                        .filter(c -> c.contains("nms[NmsGranted]"))
                        .findFirst()
                        .orElseThrow();
        assertThat(lpGranted).contains("lp-join same=true perm=true");
        assertThat(log).anyMatch(l -> l.contains("NmsGranted: lp-login LpBot data=true injected"));
        assertThat(exit).isZero();
        assertThat(log)
                .anyMatch(l -> l.contains("Eris granted plugin NmsGranted access to Minecraft"))
                .noneMatch(l -> l.contains("Eris granted plugin NmsUngranted"))
                .anyMatch(l -> l.contains("Eris enabled 2 of 2 plugin(s)"));
        // The only WARNs are the three that official NeoForge prints on this harness too (no
        // console
        // terminal, the Windows union path of the assets URL, offline mode); no ERROR at all.
        assertThat(
                        LogParser.parse(log).stream()
                                .filter(e -> e.level().equals("WARN") || e.level().equals("ERROR"))
                                // Vanilla's lag notice depends on how busy the machine is.
                                .filter(e -> !e.message().startsWith("Can't keep up!"))
                                // Eris's own one-time notice that the grant turned the facade on.
                                .filter(e ->
                                        !e.message().startsWith("The CraftBukkit facade is on"))
                                .map(e -> e.level() + " " + e.logger())
                                .distinct()
                                .toList())
                .as("WARN/ERROR sources on a server that only runs the fixtures")
                .isSubsetOf(
                        "WARN log4j-status",
                        "WARN minecraft/VanillaPackResourcesBuilder",
                        "WARN minecraft/DedicatedServer");
    }
}
