// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.PermissionDefault;
import org.bukkit.permissions.Permission;
import org.junit.jupiter.api.Test;

/** ADR-014 Amendment F: a definition that exists before the vanilla tree is declared wins. */
@SuppressWarnings("removal")
class VanillaCommandDeclarationTest {

    @Test
    void aDeclarationOfTheSameNameWinsAndIsStillAChild() {
        FakeBridge bridge = new FakeBridge();
        ErisServer server = new ErisServer(bridge);
        server.install(
                new ErisPluginManager(server, new dev.brms.eris.plugin.event.EventBus(e -> false)),
                null);
        Permission own =
                new Permission(
                        "minecraft.command.list",
                        "mine",
                        org.bukkit.permissions.PermissionDefault.TRUE);
        server.getPluginManager().addPermission(own);

        VanillaCommandPermissions.register(server);

        assertThat(server.getPluginManager().getPermission("minecraft.command.list")).isSameAs(own);
        assertThat(server.getPluginManager().getPermission("minecraft.command").getChildren())
                .containsEntry("minecraft.command.list", true)
                .hasSize(78);
        assertThat(bridge.permissions().node("minecraft.command.list").orElseThrow().defaultValue())
                .isEqualTo(PermissionDefault.TRUE);
    }

    /** eris.toml loaded before the plugins: its node is there first and wins. */
    @Test
    void anEarlyPermissionsFileWins() {
        FakeBridge bridge = new FakeBridge();
        ErisServer server = new ErisServer(bridge);
        server.install(
                new ErisPluginManager(server, new dev.brms.eris.plugin.event.EventBus(e -> false)),
                null);
        ServerPermissions.register(
                server,
                dev.brms.eris.meta.config.ErisConfigFile.parse(
                        "[permissions.nodes.\"minecraft.command.list\"]\ndefault = \"true\"\n"),
                server.getLogger());

        VanillaCommandPermissions.register(server);

        assertThat(bridge.permissions().node("minecraft.command.list").orElseThrow().defaultValue())
                .isEqualTo(PermissionDefault.TRUE);
        assertThat(server.getPluginManager().getPermission("minecraft.command").getChildren())
                .containsEntry("minecraft.command.list", true);
    }
}
