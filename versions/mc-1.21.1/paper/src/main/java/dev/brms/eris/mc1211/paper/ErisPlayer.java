// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPlayer;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Server;
import org.bukkit.permissions.Permission;

/** A {@code Player} backed by a {@link PlayerBridge}: identity, text and permissions only. */
@SuppressWarnings("unchecked") // inherited stubs use erased signatures
final class ErisPlayer extends UnsupportedPlayer {

    private final ErisServer server;
    private final PlayerBridge bridge;

    ErisPlayer(ErisServer server, PlayerBridge bridge) {
        this.server = server;
        this.bridge = bridge;
    }

    PlayerBridge bridge() {
        return bridge;
    }

    @Override
    public String getName() {
        return bridge.name();
    }

    @Override
    public Component name() {
        return Component.text(bridge.name());
    }

    @Override
    public UUID getUniqueId() {
        return bridge.uuid();
    }

    @Override
    public Server getServer() {
        return server;
    }

    @Override
    public boolean isOnline() {
        return server.isOnline(bridge.uuid());
    }

    @Override
    public void sendMessage(String message) {
        SenderSupport.send(bridge, message);
    }

    @Override
    public void sendMessage(String... messages) {
        SenderSupport.send(bridge, messages);
    }

    @Override
    public void sendMessage(UUID sender, String message) {
        SenderSupport.send(bridge, sender, message);
    }

    @Override
    public void sendMessage(UUID sender, String... messages) {
        SenderSupport.send(bridge, messages);
    }

    @Override
    public void sendMessage(Component message) {
        SenderSupport.send(bridge, message);
    }

    @Override
    public boolean hasPermission(String name) {
        return SenderSupport.has(bridge, name);
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return SenderSupport.has(bridge, perm);
    }

    @Override
    public boolean isPermissionSet(String name) {
        return true;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof ErisPlayer player && player.bridge.uuid().equals(bridge.uuid());
    }

    @Override
    public int hashCode() {
        return bridge.uuid().hashCode();
    }

    @Override
    public String toString() {
        return "ErisPlayer{" + bridge.name() + "}";
    }
}
