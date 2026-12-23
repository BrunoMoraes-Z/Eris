// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PermissionDefault;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Tri;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.PluginManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-014 Amendment F on a running binding (one per JVM): the permission tree of the vanilla
 * commands, as Paper declares it, ahead of a late eris.toml.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
@SuppressWarnings({"deprecation", "removal"})
class VanillaCommandPermissionsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path root) throws IOException {
        Path plugins = Files.createDirectories(root.resolve("plugins"));
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(
                root.resolve("eris.toml"),
                """
                [permissions]
                load-before-plugins = false
                [permissions.nodes."minecraft.command.list"]
                default = "true"
                """);
        bridge.serverInfo.pluginsFolder = plugins;
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        bridge.tick(1);
    }

    @AfterAll
    void stop() {
        if (binding != null) {
            binding.close();
        }
    }

    private static PluginManager manager() {
        return Bukkit.getPluginManager();
    }

    private PermissionNodeSpec spec(String name) {
        return bridge.permissions.node(name).orElseThrow(() -> new AssertionError(name));
    }

    @Test
    @Order(1)
    void theWholeTreeIsDeclaredWithPapersDefaults() {
        assertThat(VanillaCommandPermissions.names()).hasSize(80).doesNotHaveDuplicates();
        for (String name : VanillaCommandPermissions.names()) {
            boolean everyone =
                    name.startsWith("minecraft.command.")
                            && VanillaCommandPermissions.EVERYONE.contains(
                                    name.substring("minecraft.command.".length()));
            Permission permission = manager().getPermission(name);
            assertThat(permission).as(name).isNotNull();
            assertThat(permission.getDefault())
                    .as(name)
                    .isEqualTo(
                            everyone
                                    ? org.bukkit.permissions.PermissionDefault.TRUE
                                    : org.bukkit.permissions.PermissionDefault.OP);
            assertThat(spec(name).owner()).as(name).isEqualTo(ProviderKind.PLUGIN);
            assertThat(spec(name).defaultValue())
                    .as(name)
                    .isEqualTo(everyone ? PermissionDefault.TRUE : PermissionDefault.OP);
        }
        assertThat(VanillaCommandPermissions.EVERYONE)
                .containsExactlyInAnyOrder("help", "me", "msg", "teammsg", "trigger");
        assertThat(manager().getPermission("minecraft").getChildren())
                .containsEntry("minecraft.command", true);
        // The late file declared minecraft.command.list again and was skipped.
        assertThat(manager().getPermission("minecraft.command").getChildren()).hasSize(78);
    }

    @Test
    @Order(2)
    void theParentGrantedByAnAttachmentGrantsItsChildren() {
        bridge.connect("Vanilla");
        Player player = Bukkit.getPlayer("Vanilla");
        UUID id = player.getUniqueId();
        assertThat(player.hasPermission("minecraft.command.list")).isFalse();
        assertThat(player.hasPermission("minecraft.command.msg")).isTrue();
        assertThat(bridge.permissions.checkExplicit(id, "minecraft.command.list"))
                .isEqualTo(Tri.UNDEFINED);

        player.addAttachment(manager().getPlugin("Hello"), "minecraft.command", true);

        assertThat(bridge.permissions.checkExplicit(id, "minecraft.command.list"))
                .isEqualTo(Tri.TRUE);
        assertThat(player.hasPermission("minecraft.command.list")).isTrue();
    }

    @Test
    @Order(3)
    void setDefaultReachesTheNodeSpec() {
        manager()
                .getPermission("minecraft.command.random")
                .setDefault(org.bukkit.permissions.PermissionDefault.TRUE);
        bridge.tick(1);

        assertThat(spec("minecraft.command.random").defaultValue())
                .isEqualTo(PermissionDefault.TRUE);
    }

    @Test
    @Order(4)
    void theNodesLeaveTheBridgeWithTheBinding() {
        assertThat(bridge.permissions.node("minecraft.command")).isPresent();

        binding.close();
        binding = null;

        for (String name : VanillaCommandPermissions.names()) {
            assertThat(bridge.permissions.node(name)).as(name).isEmpty();
        }
    }
}
