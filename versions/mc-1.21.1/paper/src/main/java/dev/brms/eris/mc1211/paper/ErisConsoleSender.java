// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedConsoleSender;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Server;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;

/** The console, or any other non-player command source, as a {@code ConsoleCommandSender}. */
@SuppressWarnings("unchecked") // inherited stubs use erased signatures
final class ErisConsoleSender extends UnsupportedConsoleSender {

    private final ErisServer server;
    private final CommandSenderBridge bridge;
    private volatile PermissibleBase attachments;

    ErisConsoleSender(ErisServer server, CommandSenderBridge bridge) {
        this.server = server;
        this.bridge = bridge;
    }

    CommandSenderBridge bridge() {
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
    public Server getServer() {
        return server;
    }

    @Override
    public org.bukkit.command.CommandSender.Spigot spigot() {
        return SenderSupport.spigot(this);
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

    /** Where the Adventure overloads end; identity and type are ignored, as on Paper. */
    @Override
    @SuppressWarnings({"deprecation", "removal"})
    public void sendMessage(
            net.kyori.adventure.identity.Identity source,
            Component message,
            net.kyori.adventure.audience.MessageType type) {
        SenderSupport.send(bridge, message);
    }

    /** The console holds every permission unless an attachment says otherwise. */
    @Override
    public boolean hasPermission(String name) {
        PermissibleBase base = attachments;
        Boolean explicit = base == null ? null : ErisPermissions.explicitValue(base, name);
        return explicit != null ? explicit : SenderSupport.has(bridge, name);
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return hasPermission(perm.getName());
    }

    @Override
    public boolean isPermissionSet(String name) {
        return true;
    }

    @Override
    public boolean isPermissionSet(Permission perm) {
        return true;
    }

    private synchronized PermissibleBase attachments() {
        if (attachments == null) {
            attachments = new PermissibleBase(this);
        }
        return attachments;
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return attachments().addAttachment(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        return attachments().addAttachment(plugin, name, value);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return attachments().addAttachment(plugin, ticks);
    }

    @Override
    public PermissionAttachment addAttachment(
            Plugin plugin, String name, boolean value, int ticks) {
        return attachments().addAttachment(plugin, name, value, ticks);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {
        attachments().removeAttachment(attachment);
    }

    @Override
    public void recalculatePermissions() {
        attachments().recalculatePermissions();
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return attachments().getEffectivePermissions();
    }

    @Override
    public void setOp(boolean value) {
        throw new UnsupportedOperationException("Cannot change operator status of server console");
    }

    @Override
    public boolean isOp() {
        return true;
    }
}
