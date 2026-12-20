// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPlayer;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionAttachment;
import org.bukkit.permissions.PermissionAttachmentInfo;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.messaging.StandardMessenger;

/**
 * A {@code Player} backed by a {@link PlayerBridge}: identity, text, permissions, the {@code
 * OfflinePlayer} view, metadata, plugin messaging and the M2 state (world, location, teleport, game
 * mode, food, flight, kick, respawn point, display name). It is a living entity ({@link
 * ErisLivingEntity}), so it inherits the entity and health members.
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
    private volatile Component displayName;

    protected ErisPlayer(ErisServer server, PlayerBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
        this.offline = new OfflineView(server, bridge.uuid(), bridge.name());
        this.subject = server.permissions().attach(bridge.uuid(), this);
    }

    /** The bridge player this wrapper stands for (facade use). */
    public final PlayerBridge bridge() {
        return bridge;
    }

    /**
     * The permissible Eris created for this player and routes through the permission bridge. A
     * facade that lets plugins replace the permissible (CraftBukkit's {@code perm} field, which
     * LuckPerms injects into) compares against this object to know whether it was replaced.
     */
    public final PermissibleBase defaultPermissible() {
        return subject.base;
    }

    /**
     * Tells the permission bridge where to read the player's current permissible from, so a
     * permissible a plugin swapped in is honoured for mod-side checks too.
     */
    public final void permissibleSource(java.util.function.Supplier<PermissibleBase> source) {
        subject.source = source;
        server.permissions().invalidate(bridge.uuid());
    }

    /** Drops the permission answers the bridge cached for this player (facade use). */
    public final void invalidatePermissions() {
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
        return (Player) self();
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

    // --- M2: state --------------------------------------------------------------------------

    @Override
    public boolean isValid() {
        return isOnline();
    }

    /**
     * Paper cannot remove a player this way; the bridge contract kicks (see EntityBridge#remove).
     */
    @Override
    public void remove() {
        kickPlayer("Removed from the world");
    }

    @Override
    public GameMode getGameMode() {
        return switch (bridge.gameMode()) {
            case SURVIVAL -> GameMode.SURVIVAL;
            case CREATIVE -> GameMode.CREATIVE;
            case ADVENTURE -> GameMode.ADVENTURE;
            case SPECTATOR -> GameMode.SPECTATOR;
        };
    }

    @Override
    public void setGameMode(GameMode mode) {
        if (mode == null) {
            throw new IllegalArgumentException("GameMode cannot be null");
        }
        GameModeKind kind = GameModeKind.valueOf(mode.name());
        AsyncGuard.run(server, "HumanEntity#setGameMode", () -> bridge.setGameMode(kind));
    }

    @Override
    public int getFoodLevel() {
        return bridge.foodLevel();
    }

    @Override
    public void setFoodLevel(int value) {
        AsyncGuard.run(server, "HumanEntity#setFoodLevel", () -> bridge.setFoodLevel(value));
    }

    @Override
    public float getSaturation() {
        return bridge.saturation();
    }

    @Override
    public void setSaturation(float value) {
        AsyncGuard.run(server, "HumanEntity#setSaturation", () -> bridge.setSaturation(value));
    }

    @Override
    public boolean getAllowFlight() {
        return bridge.allowFlight();
    }

    @Override
    public void setAllowFlight(boolean flight) {
        AsyncGuard.run(server, "Player#setAllowFlight", () -> bridge.setAllowFlight(flight));
    }

    @Override
    public boolean isFlying() {
        return bridge.isFlying();
    }

    @Override
    public void setFlying(boolean value) {
        if (!getAllowFlight() && value) {
            throw new IllegalArgumentException(
                    "Cannot make player fly if getAllowFlight() is false");
        }
        AsyncGuard.run(server, "Player#setFlying", () -> bridge.setFlying(value));
    }

    @Override
    public void kickPlayer(String message) {
        AsyncGuard.catchOp(server, AsyncGuard.PLAYER_KICK);
        bridge.kick(message == null ? "" : message);
    }

    @Override
    public void kick() {
        kick(null);
    }

    @Override
    public void kick(Component message) {
        AsyncGuard.catchOp(server, AsyncGuard.PLAYER_KICK);
        bridge.kick(
                message == null
                        ? ""
                        : LegacyComponentSerializer.legacySection().serialize(message));
    }

    /**
     * The platform fires PlayerKickEvent from what the game does, and reports a bridge kick as
     * PLUGIN; the cause argument is ignored.
     */
    @Override
    public void kick(Component message, PlayerKickEvent.Cause cause) {
        kick(message);
    }

    @Override
    public Location getRespawnLocation() {
        AsyncGuard.catchOp(server, AsyncGuard.PLAYER_RESPAWN_POINT);
        return bridge.respawnPoint().map(server.objects()::location).orElse(null);
    }

    @Override
    public Location getBedSpawnLocation() {
        return getRespawnLocation();
    }

    @Override
    public Component displayName() {
        Component current = displayName;
        return current != null ? current : Component.text(bridge.name());
    }

    @Override
    public void displayName(Component name) {
        this.displayName = name;
    }

    @Override
    public String getDisplayName() {
        return LegacyComponentSerializer.legacySection().serialize(displayName());
    }

    @Override
    public void setDisplayName(String name) {
        this.displayName =
                name == null ? null : LegacyComponentSerializer.legacySection().deserialize(name);
    }

    /** {@code CraftPlayer#teleport} refuses a player with no health or a removed one. */
    @Override
    protected boolean canTeleport() {
        return super.canTeleport() && bridge.health() != 0;
    }

    /** Players get {@code PlayerTeleportEvent} with the cause and the relative flags. */
    @Override
    protected Location decide(
            Location from,
            Location to,
            PlayerTeleportEvent.TeleportCause cause,
            java.util.Set<io.papermc.paper.entity.TeleportFlag> flags) {
        if (!server.erisPluginManager().hasListeners(PlayerTeleportEvent.class)) {
            return to;
        }
        java.util.Set<io.papermc.paper.entity.TeleportFlag.Relative> relative =
                new java.util.HashSet<>();
        for (var flag : flags) {
            if (flag instanceof io.papermc.paper.entity.TeleportFlag.Relative r) {
                relative.add(r);
            }
        }
        PlayerTeleportEvent event =
                new PlayerTeleportEvent(
                        getPlayer(), from, to, cause, java.util.Set.copyOf(relative));
        server.erisPluginManager().callEvent(event);
        return event.isCancelled() ? null : event.getTo();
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

    // --- inventories (ADR-020) ------------------------------------------------------------------

    private volatile ErisPlayerInventory inventory;

    @Override
    public org.bukkit.inventory.PlayerInventory getInventory() {
        ErisPlayerInventory view = inventory;
        if (view == null) {
            view = inventory = server.objects().playerInventory(bridge.inventory(), this);
        }
        return view;
    }

    @Override
    public org.bukkit.inventory.Inventory getEnderChest() {
        return server.objects().inventory(bridge.enderChest());
    }

    @Override
    public org.bukkit.inventory.ItemStack getItemInHand() {
        return getInventory().getItemInMainHand();
    }

    @Override
    public void setItemInHand(org.bukkit.inventory.ItemStack item) {
        getInventory().setItemInMainHand(item);
    }

    @Override
    public org.bukkit.inventory.ItemStack getItemOnCursor() {
        return server.items().stack(bridge.cursorItem());
    }

    @Override
    public void setItemOnCursor(org.bukkit.inventory.ItemStack item) {
        bridge.setCursorItem(server.items().snapshotOf(item));
    }

    @Override
    public org.bukkit.inventory.InventoryView getOpenInventory() {
        dev.brms.eris.bridge.OpenView view = bridge.openView();
        return server.objects().view(this, view);
    }

    @Override
    public org.bukkit.inventory.InventoryView openInventory(
            org.bukkit.inventory.Inventory inventory) {
        if (!(inventory instanceof ErisInventory erisInventory)) {
            throw new IllegalArgumentException("Only Eris inventories can be opened: " + inventory);
        }
        String title = erisInventory.title() == null ? "Chest" : erisInventory.title();
        server.objects().pin(erisInventory);
        boolean opened = bridge.open(erisInventory.bridge(), title);
        // A plugin that cancelled InventoryOpenEvent closed the screen again: Paper returns null.
        dev.brms.eris.bridge.OpenView view = bridge.openView();
        if (!opened || view.top().isEmpty()) {
            server.objects().unpin(erisInventory.bridge());
            return null;
        }
        return server.objects().view(this, view);
    }

    @Override
    public void openInventory(org.bukkit.inventory.InventoryView view) {
        openInventory(view.getTopInventory());
    }

    @Override
    public void closeInventory() {
        bridge.closeInventory();
    }

    @Override
    public void closeInventory(org.bukkit.event.inventory.InventoryCloseEvent.Reason reason) {
        bridge.closeInventory();
    }

    @Override
    public void updateInventory() {
        bridge.updateInventory();
    }
}
