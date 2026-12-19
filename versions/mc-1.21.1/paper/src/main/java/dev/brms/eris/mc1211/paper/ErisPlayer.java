// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPlayer;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.StandardMessenger;

/**
 * A {@code Player} backed by a {@link PlayerBridge}: identity, text, permissions, the {@code
 * OfflinePlayer} view, metadata and plugin messaging so far.
 *
 * <p>Public and non-final only so the CraftBukkit facade (ADR-012) can extend it from its own
 * loader; the constructor is protected and nothing here is meant for plugins. Plugins reach a
 * player only through {@code org.bukkit.entity.Player}.
 */
@SuppressWarnings({"unchecked", "this-escape"}) // erased stubs; subclasses are the facade
public class ErisPlayer extends UnsupportedPlayer {

    private final ErisServer server;
    private final PlayerBridge bridge;
    private final OfflineView offline;
    private final ErisPermissions.Subject subject;

    protected ErisPlayer(ErisServer server, PlayerBridge bridge) {
        this.server = server;
        this.bridge = bridge;
        this.offline = new OfflineView(server, bridge.uuid(), bridge.name());
        this.subject = server.permissions().attach(bridge.uuid(), this);
    }

    /** The bridge player this wrapper stands for (facade use). */
    protected final PlayerBridge bridge() {
        return bridge;
    }

    /**
     * The permissible Eris created for this player and routes through the permission bridge. A
     * facade that lets plugins replace the permissible (CraftBukkit's {@code perm} field, which
     * LuckPerms injects into) compares against this object to know whether it was replaced.
     */
    protected final PermissibleBase defaultPermissible() {
        return subject.base;
    }

    /**
     * Tells the permission bridge where to read the player's current permissible from, so a
     * permissible a plugin swapped in is honoured for mod-side checks too.
     */
    protected final void permissibleSource(java.util.function.Supplier<PermissibleBase> source) {
        subject.source = source;
        server.permissions().invalidate(bridge.uuid());
    }

    /** Drops the permission answers the bridge cached for this player (facade use). */
    protected final void invalidatePermissions() {
        server.permissions().invalidate(bridge.uuid());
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

    // --- Kick -----------------------------------------------------------------------------

    @Override
    public void kick() {
        kick(null);
    }

    @Override
    public void kick(Component message) {
        kick(message, org.bukkit.event.player.PlayerKickEvent.Cause.PLUGIN);
    }

    @Override
    public void kick(Component message, org.bukkit.event.player.PlayerKickEvent.Cause cause) {
        // The cause is reported by the platform from what the game does; a plugin kick is PLUGIN.
        bridge.kick(
                message == null
                        ? "Kicked by an operator"
                        : net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer
                                .legacySection()
                                .serialize(message));
    }

    @Override
    @SuppressWarnings("deprecation")
    public void kickPlayer(String message) {
        bridge.kick(message == null ? "Kicked by an operator" : message);
    }

    // --- Permissible ----------------------------------------------------------------------

    @Override
    public boolean hasPermission(String name) {
        return server.permissions().has(bridge.uuid(), name);
    }

    @Override
    public boolean hasPermission(Permission perm) {
        return server.permissions().has(bridge.uuid(), perm);
    }

    @Override
    public boolean isPermissionSet(String name) {
        return server.permissions().isSet(subject, name);
    }

    @Override
    public boolean isPermissionSet(Permission perm) {
        return server.permissions().isSet(subject, perm.getName());
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin) {
        return subject.base.addAttachment(plugin);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, String name, boolean value) {
        return subject.base.addAttachment(plugin, name, value);
    }

    @Override
    public PermissionAttachment addAttachment(Plugin plugin, int ticks) {
        return subject.base.addAttachment(plugin, ticks);
    }

    @Override
    public PermissionAttachment addAttachment(
            Plugin plugin, String name, boolean value, int ticks) {
        return subject.base.addAttachment(plugin, name, value, ticks);
    }

    @Override
    public void removeAttachment(PermissionAttachment attachment) {
        subject.base.removeAttachment(attachment);
        server.permissions().recalculate(subject);
    }

    @Override
    public void recalculatePermissions() {
        server.permissions().recalculate(subject);
    }

    @Override
    public Set<PermissionAttachmentInfo> getEffectivePermissions() {
        return subject.base.getEffectivePermissions();
    }

    @Override
    public boolean isOp() {
        return offline.isOp();
    }

    @Override
    public void setOp(boolean value) {
        offline.setOp(value);
    }

    // --- OfflinePlayer --------------------------------------------------------------------

    @Override
    public Player getPlayer() {
        return this;
    }

    @Override
    public boolean isBanned() {
        return offline.isBanned();
    }

    @Override
    public boolean isWhitelisted() {
        return offline.isWhitelisted();
    }

    @Override
    public void setWhitelisted(boolean value) {
        offline.setWhitelisted(value);
    }

    @Override
    public boolean hasPlayedBefore() {
        return offline.hasPlayedBefore();
    }

    @Override
    public long getFirstPlayed() {
        return offline.firstPlayed();
    }

    @Override
    public long getLastPlayed() {
        return offline.lastPlayed();
    }

    @Override
    public long getLastLogin() {
        return offline.lastPlayed();
    }

    @Override
    public long getLastSeen() {
        return offline.lastPlayed();
    }

    @Override
    public PlayerProfile getPlayerProfile() {
        return offline.profile();
    }

    @Override
    public Map<String, Object> serialize() {
        return Map.of("name", bridge.name());
    }

    // --- Metadata and plugin messaging ----------------------------------------------------

    @Override
    public void setMetadata(String key, MetadataValue value) {
        server.playerMetadata().setMetadata(bridge.uuid(), key, value);
    }

    @Override
    public List<MetadataValue> getMetadata(String key) {
        return server.playerMetadata().getMetadata(bridge.uuid(), key);
    }

    @Override
    public boolean hasMetadata(String key) {
        return server.playerMetadata().hasMetadata(bridge.uuid(), key);
    }

    @Override
    public void removeMetadata(String key, Plugin plugin) {
        server.playerMetadata().removeMetadata(bridge.uuid(), key, plugin);
    }

    @Override
    public void sendPluginMessage(Plugin source, String channel, byte[] message) {
        StandardMessenger.validatePluginMessage(server.getMessenger(), source, channel, message);
        // Outgoing plugin messages are optional in the bridge (ARCHITECTURE 8.4): validated and
        // dropped until a payload bridge exists.
    }

    @Override
    public Set<String> getListeningPluginChannels() {
        return Set.of();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof OfflinePlayer player && bridge.uuid().equals(player.getUniqueId());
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
