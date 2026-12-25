// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBlockCommandSender;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Server;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;

/** A command block as a {@code BlockCommandSender} (ADR-034 Amendment A). */
@SuppressWarnings("unchecked") // inherited stubs use erased signatures
final class ErisBlockCommandSender extends UnsupportedBlockCommandSender {

    private final ErisServer server;
    private final CommandSenderBridge bridge;
    private final ConsoleLikePermissions permissions;

    ErisBlockCommandSender(ErisServer server, CommandSenderBridge bridge) {
        this.server = server;
        this.bridge = bridge;
        this.permissions = new ConsoleLikePermissions(bridge);
    }

    CommandSenderBridge bridge() {
        return bridge;
    }

    /** The block that runs the command, from the sender's {@code blockOrigin()}. */
    @Override
    public org.bukkit.block.Block getBlock() {
        dev.brms.eris.bridge.LocationRecord at = bridge.blockOrigin();
        if (at == null) {
            throw new IllegalStateException("The command block has no position");
        }
        return server.objects()
                .worldByKey(at.worldKey())
                .getBlockAt(
                        (int) Math.floor(at.x()),
                        (int) Math.floor(at.y()),
                        (int) Math.floor(at.z()));
    }

    /** {@code CommandSourceStack#getTextName}: "@" or the command block's custom name. */
    @Override
    public String getName() {
        return bridge.name();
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
    public Component name() {
        return Component.text(getName());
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
        return permissions.has(name);
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return permissions.has(perm.getName());
    }

    @Override
    public boolean isPermissionSet(String name) {
        return true;
    }

    @Override
    public boolean isPermissionSet(Permission perm) {
        return true;
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return permissions.base().addAttachment(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        return permissions.base().addAttachment(plugin, name, value);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return permissions.base().addAttachment(plugin, ticks);
    }

    @Override
    public PermissionAttachment addAttachment(
            Plugin plugin, String name, boolean value, int ticks) {
        return permissions.base().addAttachment(plugin, name, value, ticks);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {
        permissions.base().removeAttachment(attachment);
    }

    @Override
    public void recalculatePermissions() {
        permissions.base().recalculatePermissions();
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return permissions.effective();
    }

    @Override
    public boolean isOp() {
        return true;
    }

    @Override
    public void setOp(boolean value) {
        throw new UnsupportedOperationException("Cannot change operator status of a server sender");
    }
}
