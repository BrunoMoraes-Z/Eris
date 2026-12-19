// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedConsoleSender;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Server;
import org.bukkit.permissions.Permission;

/** The console, or any other non-player command source, as a {@code ConsoleCommandSender}. */
@SuppressWarnings("unchecked") // inherited stubs use erased signatures
final class ErisConsoleSender extends UnsupportedConsoleSender {

    private final ErisServer server;
    private final CommandSenderBridge bridge;

    ErisConsoleSender(ErisServer server, CommandSenderBridge bridge) {
        this.server = server;
        this.bridge = bridge;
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
    public Server getServer() {
        return server;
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
    public boolean isOp() {
        return true;
    }
}
