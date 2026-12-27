// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.MachineIdentity;
import dev.brms.eris.bridge.PlayerBridge;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.md_5.bungee.api.chat.BaseComponent;
import org.bukkit.Server;
import org.bukkit.command.CommandSender;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;

/**
 * The sender of a plugin command that a mod machine runs (ADR-040 section 6, item 4). It is a plain
 * {@code CommandSender}: no {@code Player}, {@code Entity}, {@code ConsoleCommandSender} or {@code
 * BlockCommandSender}, so that no plugin takes it for the owner's player, caches it under his UUID
 * or takes it for the console. Plugins trust such a sender, so {@link MachineGate} decides before a
 * plugin's code sees it. It is made for one command, never stored by Eris, and equal only to
 * itself.
 */
@SuppressWarnings("deprecation") // the deprecated members are answered too
final class ErisMachineCommandSender implements CommandSender {

    /** The platform's machine object of a command ignores the node and answers for its level. */
    private static final String LEVEL_NODE = "eris.command.machine";

    private final ErisServer server;
    private final PlayerBridge bridge;
    private final String name;
    private final UUID owner;

    ErisMachineCommandSender(ErisServer server, PlayerBridge bridge, MachineIdentity identity) {
        this.server = server;
        this.bridge = bridge;
        // No player name has a '#'; a shared identity already starts with one.
        this.name =
                identity.kind() == MachineIdentity.Kind.SHARED
                        ? identity.name()
                        : "#" + identity.name();
        this.owner = identity.uuid();
    }

    /** The machine object of this command, for a command it dispatches. */
    PlayerBridge bridge() {
        return bridge;
    }

    /**
     * The gate (ADR-040 section 6, item 4a), asked at each call: the machine's own UUID is on the
     * operator list and the command source has at least the level of a sender that is no player. A
     * failure refuses.
     */
    @Override
    public boolean isOp() {
        try {
            return server.permissions().isOperator(owner) && bridge.hasPermission(LEVEL_NODE);
        } catch (VirtualMachineError e) {
            throw e;
        } catch (Throwable e) {
            return false;
        }
    }

    @Override
    public void setOp(boolean value) {
        throw new UnsupportedOperationException("Cannot change operator status of a machine");
    }

    @Override
    public boolean hasPermission(String permission) {
        return server.permissions().byDefault(isOp(), permission);
    }

    @Override
    public boolean hasPermission(Permission permission) {
        return server.permissions().byDefault(isOp(), permission);
    }

    @Override
    public boolean isPermissionSet(String permission) {
        return false;
    }

    @Override
    public boolean isPermissionSet(Permission permission) {
        return false;
    }

    /** An attachment that is attached to nothing: a plugin may set it, nothing reads it. */
    private PermissionAttachment unattached(Plugin plugin) {
        return new PermissionAttachment(plugin, this);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return unattached(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String permission, boolean value) {
        return unattached(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return unattached(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(
            Plugin plugin, String permission, boolean value, int ticks) {
        return unattached(plugin);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {}

    @Override
    public void recalculatePermissions() {}

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return Set.of();
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public Component name() {
        return Component.text(name);
    }

    @Override
    public Server getServer() {
        return server;
    }

    // --- nobody reads a machine's replies -------------------------------------------------------

    @Override
    public void sendMessage(String message) {}

    @Override
    public void sendMessage(String... messages) {}

    @Override
    public void sendMessage(UUID sender, String message) {}

    @Override
    public void sendMessage(UUID sender, String... messages) {}

    @Override
    public CommandSender.Spigot spigot() {
        return SPIGOT;
    }

    private static final CommandSender.Spigot SPIGOT =
            new CommandSender.Spigot() {
                @Override
                public void sendMessage(BaseComponent component) {}

                @Override
                public void sendMessage(BaseComponent... components) {}

                @Override
                public void sendMessage(UUID sender, BaseComponent component) {}

                @Override
                public void sendMessage(UUID sender, BaseComponent... components) {}
            };

    @Override
    public String toString() {
        return "ErisMachineCommandSender{" + name + "}";
    }
}
