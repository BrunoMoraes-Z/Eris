// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandOwner;
import dev.brms.eris.bridge.PermissionDefault;
import org.bukkit.permissions.Permission;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * What exists before Eris declares a Bukkit command or permission wins, on a server with no
 * binding.
 */
@SuppressWarnings("removal")
class BuiltInCommandDeclarationTest {

    private final FakeBridge bridge = new FakeBridge();
    private ErisServer server;

    @BeforeEach
    void start() {
        server = new ErisServer(bridge);
        server.install(new ErisPluginManager(server), null);
    }

    @Test
    void aPermissionThatIsDefinedAlreadyWinsAndIsStillAChild() {
        Permission own =
                new Permission(
                        "bukkit.command.version",
                        "mine",
                        org.bukkit.permissions.PermissionDefault.OP);
        server.getPluginManager().addPermission(own);

        BukkitCommandPermissions.register(server);

        assertThat(server.getPluginManager().getPermission("bukkit.command.version")).isSameAs(own);
        assertThat(
                        bridge.permissions()
                                .node("bukkit.command.version")
                                .orElseThrow()
                                .defaultValue())
                .isEqualTo(PermissionDefault.OP);
        assertThat(server.getPluginManager().getPermission("bukkit.command").getChildren())
                .containsEntry("bukkit.command.version", true);
    }

    @Test
    void aModThatOwnsTheNameKeepsIt() {
        CommandHandler mod = (sender, label, args) -> true;
        bridge.commands.put("version", mod);
        bridge.gameCommands.put("version", CommandOwner.MOD);

        server.simpleCommandMap().bridgeBuiltIns();

        assertThat(bridge.commands.get("version")).isSameAs(mod);
        assertThat(bridge.commands).containsKeys("ver", "bukkit:version", "plugins");
    }

    @Test
    void releasingThemTakesThemOutOfTheDispatcher() {
        server.simpleCommandMap().bridgeBuiltIns();
        assertThat(bridge.commands).containsKeys(BuiltInCommandsTest.LABELS);

        server.simpleCommandMap().releaseBuiltIns();

        assertThat(bridge.commands).doesNotContainKeys(BuiltInCommandsTest.LABELS);
    }
}
