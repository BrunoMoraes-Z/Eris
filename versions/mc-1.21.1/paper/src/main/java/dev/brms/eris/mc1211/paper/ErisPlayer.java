// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.bridge.GameModeKind;
import dev.brms.eris.bridge.InventoryClose;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPlayer;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import net.kyori.adventure.translation.GlobalTranslator;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.OfflinePlayer;
import org.bukkit.Server;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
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
@SuppressWarnings({
    "unchecked",
    "this-escape",
    "deprecation",
    "removal",
    "rawtypes"
}) // erased stubs; subclasses are the facade
@org.bukkit.configuration.serialization.SerializableAs("Player")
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

    /**
     * {@code hasPermission} while a plugin's permissible replaced Eris's: mods are still asked
     * (ADR-014, Amendment D.5; facade use).
     */
    public final boolean replacedHasPermission(PermissibleBase replacement, String name) {
        return server.permissions().replacedHas(bridge.uuid(), replacement, name);
    }

    /** The {@code Permission} overload of {@link #replacedHasPermission}. */
    public final boolean replacedHasPermission(PermissibleBase replacement, Permission perm) {
        return server.permissions().replacedHas(bridge.uuid(), replacement, perm);
    }

    /** {@code isPermissionSet} while the permissible is replaced (facade use). */
    public final boolean replacedIsPermissionSet(PermissibleBase replacement, String name) {
        return server.permissions().replacedIsSet(bridge.uuid(), replacement, name);
    }

    /** The {@code Permission} overload of {@link #replacedIsPermissionSet}. */
    public final boolean replacedIsPermissionSet(PermissibleBase replacement, Permission perm) {
        return server.permissions().replacedIsSet(bridge.uuid(), replacement, perm);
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
    public org.bukkit.scoreboard.Scoreboard getScoreboard() {
        return server.scoreboards().wrap(server.bridge().scoreboards().shownTo(bridge));
    }

    /**
     * Paper's {@code CraftPlayer#setScoreboard}. Off the server thread the change runs on the next
     * tick, and does nothing if the player has left by then.
     */
    @Override
    public void setScoreboard(org.bukkit.scoreboard.Scoreboard scoreboard) {
        String noConnection = "Cannot set scoreboard yet (invalid player connection)";
        com.google.common.base.Preconditions.checkArgument(
                scoreboard != null, "Scoreboard cannot be null");
        boolean primary = server.isPrimaryThread();
        com.google.common.base.Preconditions.checkState(primary || isOnline(), noConnection);
        com.google.common.base.Preconditions.checkArgument(
                scoreboard instanceof ErisScoreboard,
                "Cannot set player scoreboard to an unregistered Scoreboard");
        var target = ((ErisScoreboard) scoreboard).handle();
        AsyncGuard.run(
                server,
                "Player#setScoreboard",
                () -> {
                    boolean shown = server.bridge().scoreboards().show(bridge, target);
                    com.google.common.base.Preconditions.checkState(
                            shown || !primary, noConnection);
                });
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

    /** Where the Adventure overloads end; identity and type are ignored, as on Paper. */
    @Override
    @SuppressWarnings({"deprecation", "removal"})
    public void sendMessage(
            net.kyori.adventure.identity.Identity source,
            Component message,
            net.kyori.adventure.audience.MessageType type) {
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

    // --- Bans (ADR-054). Off the main thread the ban is written first and the kick then throws
    // Paper's "Asynchronous player kick!".

    @Override
    public org.bukkit.BanEntry ban(String reason, java.util.Date expires, String source) {
        return ban(reason, expires, source, true);
    }

    @Override
    public org.bukkit.BanEntry ban(String reason, java.time.Instant expires, String source) {
        return ban(reason, date(expires), source, true);
    }

    @Override
    public org.bukkit.BanEntry ban(String reason, java.time.Duration duration, String source) {
        return ban(reason, end(duration), source, true);
    }

    @Override
    public org.bukkit.BanEntry ban(
            String reason, java.util.Date expires, String source, boolean kickPlayer) {
        org.bukkit.BanEntry entry =
                new ErisProfileBanList(server)
                        .addPlayer(getUniqueId(), getName(), reason, expires, source);
        if (kickPlayer) {
            kickPlayer(reason);
        }
        return entry;
    }

    @Override
    public org.bukkit.BanEntry ban(
            String reason, java.time.Instant expires, String source, boolean kickPlayer) {
        return ban(reason, date(expires), source, kickPlayer);
    }

    @Override
    public org.bukkit.BanEntry ban(
            String reason, java.time.Duration duration, String source, boolean kickPlayer) {
        return ban(reason, end(duration), source, kickPlayer);
    }

    /** The API default bans by name; a stale name must never pick another player. */
    @Override
    public org.bukkit.BanEntry banPlayer(
            String reason, java.util.Date expires, String source, boolean kickIfOnline) {
        return ban(reason, expires, source, kickIfOnline);
    }

    @Override
    public org.bukkit.BanEntry banIp(
            String reason, java.util.Date expires, String source, boolean kickPlayer) {
        org.bukkit.BanEntry entry =
                server.writeOnMainThread(
                        "IP ban list write",
                        () -> {
                            java.net.InetSocketAddress address = getAddress();
                            com.google.common.base.Preconditions.checkArgument(
                                    address != null, "The Address of this Player is null");
                            return new ErisIpBanList(server)
                                    .addBan(address.getAddress(), reason, expires, source);
                        });
        if (kickPlayer) {
            kickPlayer(reason);
        }
        return entry;
    }

    @Override
    public org.bukkit.BanEntry banIp(
            String reason, java.time.Instant expires, String source, boolean kickPlayer) {
        return banIp(reason, date(expires), source, kickPlayer);
    }

    @Override
    public org.bukkit.BanEntry banIp(
            String reason, java.time.Duration duration, String source, boolean kickPlayer) {
        return banIp(reason, end(duration), source, kickPlayer);
    }

    /**
     * The API default kicks between its two bans, after which the address is gone and the IP ban
     * would be lost: the address is read first, both bans are written, then the player is kicked.
     */
    @Override
    public org.bukkit.BanEntry banPlayerFull(String reason, java.util.Date expires, String source) {
        org.bukkit.BanEntry entry =
                server.writeOnMainThread(
                        "ban list write",
                        () -> {
                            java.net.InetSocketAddress address = getAddress();
                            ban(reason, expires, source, false);
                            com.google.common.base.Preconditions.checkArgument(
                                    address != null, "The Address of this Player is null");
                            return new ErisIpBanList(server)
                                    .addBan(address.getAddress(), reason, expires, source);
                        });
        kickPlayer(reason);
        return entry;
    }

    private static java.util.Date date(java.time.Instant instant) {
        return instant == null ? null : java.util.Date.from(instant);
    }

    private static java.util.Date end(java.time.Duration duration) {
        return duration == null ? null : date(java.time.Instant.now().plus(duration));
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

    private static final java.util.concurrent.atomic.AtomicBoolean PROFILE_IDENTITY_WARNED =
            new java.util.concurrent.atomic.AtomicBoolean();

    /**
     * Paper's {@code setPlayerProfile} (ADR-035): the properties of the given profile replace those
     * of the live one and the player is refreshed for itself and for everyone who can see it. Known
     * differences: the name and the UUID of the live profile never change (Paper swaps the whole
     * profile), so a profile with another name or id is applied by its properties only and one WARN
     * is logged per server run; the calling plugin's name goes to the bridge for the platform's log
     * line; off the server thread the call is queued to the next tick with the usual WARN, where
     * Paper does not guard it.
     */
    @Override
    public void setPlayerProfile(PlayerProfile profile) {
        if (profile == null) {
            throw new IllegalArgumentException("profile");
        }
        if ((profile.getId() != null && !profile.getId().equals(getUniqueId()))
                || (profile.getName() != null && !profile.getName().equals(getName()))) {
            if (PROFILE_IDENTITY_WARNED.compareAndSet(false, true)) {
                server.getLogger()
                        .warning(
                                "Changing the name or UUID through Player#setPlayerProfile is not"
                                        + " supported: only the properties of the profile are"
                                        + " applied");
            }
        }
        // A read that could not see the skin, written back unchanged (ADR-009 Amendment D).
        if (profile instanceof ErisPlayerProfile read
                && read.lacksUnreadProperties()
                && getUniqueId().equals(read.getId())) {
            return;
        }
        java.util.List<dev.brms.eris.bridge.ProfileProperty> properties =
                new java.util.ArrayList<>();
        for (com.destroystokyo.paper.profile.ProfileProperty property : profile.getProperties()) {
            properties.add(
                    new dev.brms.eris.bridge.ProfileProperty(
                            property.getName(),
                            property.getValue(),
                            java.util.Optional.ofNullable(property.getSignature())));
        }
        java.util.List<dev.brms.eris.bridge.ProfileProperty> copy =
                java.util.List.copyOf(properties);
        // A profile read from a head may hold more than the player list packet can carry.
        com.google.common.base.Preconditions.checkArgument(
                copy.size() <= ErisPlayerProfile.MAX_PROPERTIES,
                ErisPlayerProfile.TOO_MANY_PROPERTIES);
        // The caller is read now: a call queued to the next tick still names its plugin.
        String origin = CallerPlugin.name();
        AsyncGuard.run(
                server,
                "Player#setPlayerProfile",
                () -> {
                    bridge.setProfileProperties(copy, origin);
                    server.objects().rememberProfile(bridge.uuid());
                });
    }

    /**
     * Paper's {@code sendHealthUpdate(double, int, float)} (ADR-035 Amendment C): one health packet
     * to this player with exactly the given values, no validation and no server state change. Paper
     * does not guard it; off the server thread it is queued to the next tick with the usual WARN.
     */
    @Override
    public void sendHealthUpdate(double health, int foodLevel, float saturation) {
        AsyncGuard.run(
                server,
                "Player#sendHealthUpdate",
                () -> bridge.sendHealthUpdate(health, foodLevel, saturation));
    }

    /**
     * Paper's {@code sendHealthUpdate()}: the current health, food level and saturation, sent as
     * one packet. The values are read on the server thread (queued like any main-thread call).
     * Known difference: Paper scales the health by {@code healthScale / maxHealth} when {@code
     * setHealthScale} was used; Eris does not implement a health scale, so the health is sent as is
     * (checked with {@code javap}: Paper's {@code getScaledHealth} is {@code health * scale /
     * maxHealth} when scaled, plain health otherwise, with no absorption term).
     */
    @Override
    public void sendHealthUpdate() {
        AsyncGuard.run(
                server,
                "Player#sendHealthUpdate",
                () ->
                        bridge.sendHealthUpdate(
                                bridge.health(), bridge.foodLevel(), bridge.saturation()));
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
        String corrected = StandardMessenger.validateAndCorrectChannel(channel);
        // Paper sends nothing for a channel the client did not register; so does the bridge.
        String wire = PluginMessaging.toWire(corrected);
        // A reserved channel was already warned about when the plugin registered it.
        if (!bridge.sendPluginMessage(wire, message) && !server.pluginChannelReserved(wire)) {
            server.pluginMessageNotSent(source, corrected);
        }
    }

    @Override
    public Set<String> getListeningPluginChannels() {
        return PluginMessaging.toBukkit(bridge.pluginChannels());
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
        this.legacyDisplayName = null;
    }

    /**
     * The legacy text a plugin set, whose last colour codes {@code getDisplayName} keeps (Paper
     * {@code DisplayNames#getLegacy}): the serializer drops a trailing reset.
     */
    private volatile String legacyDisplayName;

    @Override
    public String getDisplayName() {
        String serialized = LegacyComponentSerializer.legacySection().serialize(displayName());
        String set = legacyDisplayName;
        return set == null ? serialized : serialized + org.bukkit.ChatColor.getLastColors(set);
    }

    @Override
    public void setDisplayName(String name) {
        this.displayName =
                name == null ? null : LegacyComponentSerializer.legacySection().deserialize(name);
        this.legacyDisplayName = name;
    }

    /**
     * As Paper: a teleport a plugin makes closes the open window, after the event accepted it and
     * before the move, unless the plugin asks to keep it. The platform closes only a window for
     * this reason, never the own screen, and does not throw for a menu that fails.
     */
    @Override
    protected void beforeMove(java.util.Set<io.papermc.paper.entity.TeleportFlag> flags) {
        if (!flags.contains(
                io.papermc.paper.entity.TeleportFlag.EntityState.RETAIN_OPEN_INVENTORY)) {
            bridge.closeInventory(InventoryClose.Reason.TELEPORT);
        }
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
        return other instanceof OfflinePlayer player
                && !(player instanceof ErisMachinePlayer)
                && bridge.uuid().equals(player.getUniqueId());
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
        // The copy of a mod machine's inventory is nothing the game can open (ADR-040).
        if (erisInventory.bridge() instanceof ErisMachineSlots) {
            return null;
        }
        // A player's own crafting inventory is part of the own menu: a second window over the
        // same slots is never opened.
        if (erisInventory instanceof CraftingSlots
                && erisInventory.getType() == org.bukkit.event.inventory.InventoryType.CRAFTING) {
            return null;
        }
        // Paper titles an untitled player inventory with its type's default title.
        String untitled =
                erisInventory instanceof org.bukkit.inventory.PlayerInventory ? "Player" : "Chest";
        String title = erisInventory.title() == null ? untitled : erisInventory.title();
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
        bridge.closeInventory(
                reason == null
                        ? InventoryClose.Reason.PLUGIN
                        : InventoryClose.Reason.valueOf(reason.name()));
    }

    @Override
    public void updateInventory() {
        bridge.updateInventory();
    }

    /**
     * A player's equipment is its inventory in Paper ({@code CraftInventoryPlayer} implements
     * {@code EntityEquipment}): an empty slot reads {@code null}, the drop chance is 1 and cannot
     * be set. Here the same behaviour sits on the equipment view.
     */
    @Override
    public org.bukkit.inventory.EntityEquipment getEquipment() {
        return new ErisEntityEquipment(server, this, bridge, true);
    }

    // --- Presentation and body state (ADR-022) --------------------------------------------------

    // --- Titles and action bar (ADR-056) ------------------------------------------------------

    /** Times, subtitle and title as one queued action; a {@code null} part is not sent. */
    private void showTitleNow(String method, int[] times, String subtitleJson, String titleJson) {
        AsyncGuard.run(
                server,
                method,
                () -> {
                    if (times != null) {
                        bridge.setTitleTimes(times[0], times[1], times[2]);
                    }
                    if (subtitleJson != null) {
                        bridge.sendSubtitleComponent(subtitleJson);
                    }
                    if (titleJson != null) {
                        bridge.sendTitleComponent(titleJson);
                    }
                });
    }

    private static String bungeeJson(net.md_5.bungee.api.chat.BaseComponent[] components) {
        return components == null ? null : Presentation.json(components);
    }

    private static String bungeeJson(net.md_5.bungee.api.chat.BaseComponent component) {
        return component == null ? null : Presentation.json(component);
    }

    @Override
    public void sendTitle(com.destroystokyo.paper.Title title) {
        java.util.Objects.requireNonNull(title, "Title is null");
        net.md_5.bungee.api.chat.BaseComponent[] subtitle = title.getSubtitle();
        showTitleNow(
                "Player#sendTitle",
                new int[] {title.getFadeIn(), title.getStay(), title.getFadeOut()},
                subtitle == null ? Presentation.json() : Presentation.json(subtitle),
                bungeeJson(title.getTitle()));
    }

    @Override
    public void updateTitle(com.destroystokyo.paper.Title title) {
        java.util.Objects.requireNonNull(title, "Title is null");
        showTitleNow(
                "Player#updateTitle",
                new int[] {title.getFadeIn(), title.getStay(), title.getFadeOut()},
                bungeeJson(title.getSubtitle()),
                bungeeJson(title.getTitle()));
    }

    @Override
    public void showTitle(net.md_5.bungee.api.chat.BaseComponent[] title) {
        showTitleNow("Player#showTitle", null, null, bungeeJson(title));
    }

    @Override
    public void showTitle(net.md_5.bungee.api.chat.BaseComponent title) {
        showTitleNow("Player#showTitle", null, null, bungeeJson(title));
    }

    @Override
    public void showTitle(
            net.md_5.bungee.api.chat.BaseComponent[] title,
            net.md_5.bungee.api.chat.BaseComponent[] subtitle,
            int fadeIn,
            int stay,
            int fadeOut) {
        showTitleNow(
                "Player#showTitle",
                new int[] {fadeIn, stay, fadeOut},
                bungeeJson(subtitle),
                bungeeJson(title));
    }

    @Override
    public void showTitle(
            net.md_5.bungee.api.chat.BaseComponent title,
            net.md_5.bungee.api.chat.BaseComponent subtitle,
            int fadeIn,
            int stay,
            int fadeOut) {
        showTitleNow(
                "Player#showTitle",
                new int[] {fadeIn, stay, fadeOut},
                bungeeJson(subtitle),
                bungeeJson(title));
    }

    @Override
    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent[] subtitle) {
        showTitleNow("Player#setSubtitle", null, bungeeJson(subtitle), null);
    }

    @Override
    public void setSubtitle(net.md_5.bungee.api.chat.BaseComponent subtitle) {
        showTitleNow("Player#setSubtitle", null, bungeeJson(subtitle), null);
    }

    @Override
    public void setTitleTimes(int fadeIn, int stay, int fadeOut) {
        showTitleNow("Player#setTitleTimes", new int[] {fadeIn, stay, fadeOut}, null, null);
    }

    @Override
    public void showTitle(net.kyori.adventure.title.Title title) {
        net.kyori.adventure.title.Title.Times times = title.times();
        showTitleNow(
                "Player#showTitle",
                times == null ? null : ticks(times),
                Presentation.json(title.subtitle()),
                Presentation.json(title.title()));
    }

    @Override
    public <T> void sendTitlePart(net.kyori.adventure.title.TitlePart<T> part, T value) {
        java.util.Objects.requireNonNull(part, "part");
        java.util.Objects.requireNonNull(value, "value");
        if (part == net.kyori.adventure.title.TitlePart.TITLE) {
            showTitleNow("Player#sendTitlePart", null, null, Presentation.json((Component) value));
        } else if (part == net.kyori.adventure.title.TitlePart.SUBTITLE) {
            showTitleNow("Player#sendTitlePart", null, Presentation.json((Component) value), null);
        } else if (part == net.kyori.adventure.title.TitlePart.TIMES) {
            showTitleNow(
                    "Player#sendTitlePart",
                    ticks((net.kyori.adventure.title.Title.Times) value),
                    null,
                    null);
        } else {
            throw new IllegalArgumentException("Unknown TitlePart");
        }
    }

    private static int[] ticks(net.kyori.adventure.title.Title.Times times) {
        return new int[] {ticks(times.fadeIn()), ticks(times.stay()), ticks(times.fadeOut())};
    }

    private static int ticks(java.time.Duration duration) {
        return duration == null ? -1 : (int) (duration.toMillis() / 50);
    }

    @Override
    public void clearTitle() {
        AsyncGuard.run(server, "Player#clearTitle", () -> bridge.clearTitle(false));
    }

    private void actionBar(String componentJson) {
        AsyncGuard.run(server, "Player#sendActionBar", () -> bridge.sendActionBar(componentJson));
    }

    @Override
    public void sendActionBar(Component message) {
        // CraftPlayer's asVanillaNullToEmpty: null sends an empty action bar.
        actionBar(Presentation.json(message == null ? Component.empty() : message));
    }

    @Override
    public void sendActionBar(String message) {
        if (message != null && !message.isEmpty()) {
            actionBar(Presentation.json(Presentation.fromLegacy(message)));
        }
    }

    @Override
    public void sendActionBar(char alternateChar, String message) {
        if (message != null && !message.isEmpty()) {
            sendActionBar(
                    org.bukkit.ChatColor.translateAlternateColorCodes(alternateChar, message));
        }
    }

    @Override
    public void sendActionBar(net.md_5.bungee.api.chat.BaseComponent... message) {
        if (message != null) {
            actionBar(Presentation.json(message));
        }
    }

    @Override
    public boolean performCommand(String command) {
        return server.dispatchCommand(this, command);
    }

    @Override
    public void sendBlockChange(Location loc, org.bukkit.block.data.BlockData block) {
        if (loc == null || block == null || loc.getWorld() == null) {
            return;
        }
        String worldKey = ((ErisWorld) loc.getWorld()).bridge().key();
        AsyncGuard.run(
                server,
                "Player#sendBlockChange",
                () ->
                        bridge.sendBlockChange(
                                worldKey,
                                loc.getBlockX(),
                                loc.getBlockY(),
                                loc.getBlockZ(),
                                ErisBlockData.asErisData(block).state()));
    }

    /**
     * Paper's {@code CraftPlayer#sendBlockChange(Location, Material, byte)}: a fake block for this
     * player only, at the position of {@code loc} whatever its world is. Known differences: Paper
     * maps the material and data through its legacy tables; here {@code data} is ignored and the
     * material's default state is sent (air for a material that is no block).
     */
    @Override
    @SuppressWarnings("deprecation")
    public void sendBlockChange(Location loc, org.bukkit.Material material, byte data) {
        java.util.Objects.requireNonNull(loc, "loc");
        java.util.Objects.requireNonNull(material, "material");
        org.bukkit.Material modern =
                material.isLegacy() ? server.getUnsafe().fromLegacy(material) : material;
        String state =
                ErisBlockData.asErisData(
                                server.createBlockData(
                                        modern.isBlock() ? modern : org.bukkit.Material.AIR))
                        .state();
        int x = loc.getBlockX();
        int y = loc.getBlockY();
        int z = loc.getBlockZ();
        AsyncGuard.run(
                server,
                "Player#sendBlockChange",
                () -> bridge.sendBlockChange(bridge.worldKey(), x, y, z, state));
    }

    /**
     * Paper's {@code CraftPlayer#sendBlockChanges}: the positions and data of the states, sent to
     * this player whatever world the states belong to. Every state is read before anything is sent.
     * Known difference: Paper batches one packet per chunk section, here each block is one packet.
     */
    @Override
    @SuppressWarnings("rawtypes")
    public void sendBlockChanges(java.util.Collection blocks) {
        com.google.common.base.Preconditions.checkArgument(
                blocks != null, "blocks must not be null");
        if (blocks.isEmpty()) {
            return;
        }
        record Change(int x, int y, int z, String state) {}
        java.util.List<Change> changes = new java.util.ArrayList<>(blocks.size());
        for (Object block : blocks) {
            // As Paper: a foreign state is a ClassCastException, a null one a NullPointerException.
            ErisBlockState state = (ErisBlockState) block;
            changes.add(
                    new Change(
                            state.getX(),
                            state.getY(),
                            state.getZ(),
                            ErisBlockData.asErisData(state.getBlockData()).state()));
        }
        AsyncGuard.run(
                server,
                "Player#sendBlockChanges",
                () -> {
                    String world = bridge.worldKey();
                    for (Change change : changes) {
                        bridge.sendBlockChange(
                                world, change.x(), change.y(), change.z(), change.state());
                    }
                });
    }

    /** Paper ignores the flag: there is nothing to suppress since 1.20. */
    @Override
    @SuppressWarnings({"rawtypes", "deprecation"})
    public void sendBlockChanges(java.util.Collection blocks, boolean suppressLightUpdates) {
        sendBlockChanges(blocks);
    }

    /**
     * Paper's {@code CraftPlayer#sendMultiBlockChange}, which the overload with the light flag
     * calls too: fake blocks in the world the player is in. The whole map is read before anything
     * is sent, with Paper's exceptions (a null map, position or data is a NullPointerException, a
     * foreign data a ClassCastException) and the last entry of a block wins. Known difference:
     * Paper batches one packet per chunk section, here each block is one packet.
     */
    @Override
    @SuppressWarnings("rawtypes")
    public void sendMultiBlockChange(java.util.Map blockChanges) {
        record At(int x, int y, int z) {}
        java.util.Map<At, String> changes = new java.util.LinkedHashMap<>();
        for (Object each : blockChanges.entrySet()) {
            java.util.Map.Entry entry = (java.util.Map.Entry) each;
            org.bukkit.block.data.BlockData data =
                    (org.bukkit.block.data.BlockData) entry.getValue();
            io.papermc.paper.math.Position position =
                    (io.papermc.paper.math.Position) entry.getKey();
            changes.put(
                    new At(position.blockX(), position.blockY(), position.blockZ()),
                    ((ErisBlockData) data).state());
        }
        AsyncGuard.run(
                server,
                "Player#sendMultiBlockChange",
                () -> {
                    String world = bridge.worldKey();
                    changes.forEach((at, state) ->
                            bridge.sendBlockChange(world, at.x(), at.y(), at.z(), state));
                });
    }

    @Override
    @SuppressWarnings("deprecation")
    public void sendTitle(String title, String subtitle) {
        sendTitle(title, subtitle, 10, 70, 20);
    }

    @Override
    public void sendTitle(String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        sendTitleNow(title, subtitle, fadeIn, stay, fadeOut);
    }

    private void sendTitleNow(String title, String subtitle, int fadeIn, int stay, int fadeOut) {
        AsyncGuard.run(
                server,
                "Player#sendTitle",
                () -> bridge.sendTitle(title, subtitle, fadeIn, stay, fadeOut));
    }

    @Override
    public void hideTitle() {
        AsyncGuard.run(server, "Player#hideTitle", () -> bridge.clearTitle(false));
    }

    @Override
    public void resetTitle() {
        AsyncGuard.run(server, "Player#resetTitle", () -> bridge.clearTitle(true));
    }

    /**
     * Paper's {@code CraftPlayer#playEffect}: one level-event packet to this player only, with no
     * world or distance check (ADR-022 Amendment C). Off the server thread it is queued with one
     * WARN, like {@code playSound}.
     */
    @Override
    public void playEffect(Location location, org.bukkit.Effect effect, int data) {
        EffectData.requireArg(effect != null, "Effect cannot be null");
        EffectData.requireArg(location != null, "Location cannot be null");
        dev.brms.eris.bridge.LocationRecord where = server.objects().record(location);
        int id = effect.getId();
        AsyncGuard.run(server, "Player#playEffect", () -> bridge.playLevelEvent(where, id, data));
    }

    /** Paper's generic overload: the data checks and conversion, then the int overload. */
    @Override
    public void playEffect(Location location, org.bukkit.Effect effect, Object data) {
        EffectData.requireArg(effect != null, "Effect cannot be null");
        playEffect(location, effect, EffectData.checked(server, effect, data));
    }

    // --- Particles (ADR-066) ------------------------------------------------------------------

    /** To this player only, whatever the distance and the location's world, as on Paper. */
    private void particles(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {
        dev.brms.eris.bridge.ParticleBurst burst =
                Particles.burst(
                        server, particle, x, y, z, count, offsetX, offsetY, offsetZ, extra, data,
                        force);
        AsyncGuard.run(server, "Player#spawnParticle", () -> bridge.spawnParticles(burst));
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle, double x, double y, double z, int count) {
        particles(particle, x, y, z, count, 0, 0, 0, 1, null, false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ) {
        particles(particle, x, y, z, count, offsetX, offsetY, offsetZ, 1, null, false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra) {
        particles(particle, x, y, z, count, offsetX, offsetY, offsetZ, extra, null, false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data) {
        particles(particle, x, y, z, count, offsetX, offsetY, offsetZ, extra, data, false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {
        particles(particle, x, y, z, count, offsetX, offsetY, offsetZ, extra, data, force);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            Object data) {
        particles(particle, x, y, z, count, offsetX, offsetY, offsetZ, 1, data, false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle, double x, double y, double z, int count, Object data) {
        particles(particle, x, y, z, count, 0, 0, 0, 1, data, false);
    }

    @Override
    public void spawnParticle(org.bukkit.Particle particle, Location location, int count) {
        particles(
                particle,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                0,
                0,
                0,
                1,
                null,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ) {
        particles(
                particle,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                1,
                null,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra) {
        particles(
                particle,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                extra,
                null,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data) {
        particles(
                particle,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                extra,
                data,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {
        particles(
                particle,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                extra,
                data,
                force);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            Object data) {
        particles(
                particle,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                1,
                data,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle, Location location, int count, Object data) {
        particles(
                particle,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                0,
                0,
                0,
                1,
                data,
                false);
    }

    // --- Sounds (ADR-056) ---------------------------------------------------------------------

    private void play(
            Location at,
            String key,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        if (at == null || key == null || category == null) {
            return;
        }
        dev.brms.eris.bridge.LocationRecord where = server.objects().record(at);
        AsyncGuard.run(
                server,
                "Player#playSound",
                () -> bridge.playSound(where, key, category.name(), volume, pitch, seed));
    }

    private void play(
            org.bukkit.entity.Entity emitter,
            String key,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        if (!(emitter instanceof ErisEntity entity) || key == null || category == null) {
            return;
        }
        dev.brms.eris.bridge.EntityBridge from = entity.entityBridge();
        AsyncGuard.run(
                server,
                "Player#playSound",
                () -> bridge.playSound(from, key, category.name(), volume, pitch, seed));
    }

    private static String soundKey(org.bukkit.Sound sound) {
        return sound == null ? null : sound.getKey().asString();
    }

    @Override
    public void playSound(Location location, org.bukkit.Sound sound, float volume, float pitch) {
        playSound(location, sound, org.bukkit.SoundCategory.MASTER, volume, pitch);
    }

    @Override
    public void playSound(
            Location location,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {
        playSound(location, sound, category, volume, pitch, Presentation.randomSeed());
    }

    @Override
    public void playSound(Location location, String sound, float volume, float pitch) {
        playSound(location, sound, org.bukkit.SoundCategory.MASTER, volume, pitch);
    }

    @Override
    public void playSound(
            Location location,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {
        play(location, sound, category, volume, pitch, Presentation.randomSeed());
    }

    @Override
    public void playSound(
            Location location,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        play(location, soundKey(sound), category, volume, pitch, seed);
    }

    @Override
    public void playSound(
            Location location,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        play(location, sound, category, volume, pitch, seed);
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity, org.bukkit.Sound sound, float volume, float pitch) {
        playSound(entity, sound, org.bukkit.SoundCategory.MASTER, volume, pitch);
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {
        playSound(entity, sound, category, volume, pitch, Presentation.randomSeed());
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity, String sound, float volume, float pitch) {
        playSound(entity, sound, org.bukkit.SoundCategory.MASTER, volume, pitch);
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {
        play(entity, sound, category, volume, pitch, Presentation.randomSeed());
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        play(entity, soundKey(sound), category, volume, pitch, seed);
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        play(entity, sound, category, volume, pitch, seed);
    }

    /** A {@code null} key or category reaches the bridge as "every one". */
    private void stop(String key, String category) {
        AsyncGuard.run(server, "Player#stopSound", () -> bridge.stopSound(key, category));
    }

    @Override
    public void stopSound(String sound) {
        if (sound != null) {
            stop(sound, null);
        }
    }

    @Override
    public void stopSound(String sound, org.bukkit.SoundCategory category) {
        if (sound != null) {
            stop(sound, category == null ? null : category.name());
        }
    }

    @Override
    public void stopSound(org.bukkit.Sound sound) {
        stopSound(soundKey(sound));
    }

    @Override
    public void stopSound(org.bukkit.Sound sound, org.bukkit.SoundCategory category) {
        stopSound(soundKey(sound), category);
    }

    @Override
    public void stopSound(org.bukkit.SoundCategory category) {
        if (category != null) {
            stop(null, category.name());
        }
    }

    @Override
    public void stopAllSounds() {
        stop(null, null);
    }

    @Override
    public void playSound(net.kyori.adventure.sound.Sound sound) {
        AdventureSound played = AdventureSound.of(sound);
        AsyncGuard.run(
                server,
                "Player#playSound",
                () ->
                        bridge.playSound(
                                bridge.location(),
                                played.key(),
                                played.category(),
                                played.volume(),
                                played.pitch(),
                                played.seed()));
    }

    @Override
    public void playSound(net.kyori.adventure.sound.Sound sound, double x, double y, double z) {
        AdventureSound played = AdventureSound.of(sound);
        AsyncGuard.run(
                server,
                "Player#playSound",
                () ->
                        bridge.playSound(
                                new dev.brms.eris.bridge.LocationRecord(
                                        bridge.worldKey(), x, y, z, 0, 0),
                                played.key(),
                                played.category(),
                                played.volume(),
                                played.pitch(),
                                played.seed()));
    }

    @Override
    public void playSound(
            net.kyori.adventure.sound.Sound sound,
            net.kyori.adventure.sound.Sound.Emitter emitter) {
        AdventureSound played = AdventureSound.of(sound);
        dev.brms.eris.bridge.EntityBridge from;
        if (emitter == net.kyori.adventure.sound.Sound.Emitter.self()) {
            from = bridge;
        } else if (emitter instanceof ErisEntity entity) {
            from = entity.entityBridge();
        } else {
            throw new IllegalArgumentException(
                    "Sound emitter must be an Entity or self(), but was: " + emitter);
        }
        AsyncGuard.run(
                server,
                "Player#playSound",
                () ->
                        bridge.playSound(
                                from,
                                played.key(),
                                played.category(),
                                played.volume(),
                                played.pitch(),
                                played.seed()));
    }

    @Override
    public void stopSound(net.kyori.adventure.sound.SoundStop stop) {
        net.kyori.adventure.key.Key key = stop.sound();
        net.kyori.adventure.sound.Sound.Source source = stop.source();
        stop(
                key == null ? null : key.asString(),
                source == null ? null : Presentation.category(source));
    }

    /** An Adventure sound, read before the action is queued. */
    private record AdventureSound(
            String key, String category, float volume, float pitch, long seed) {

        static AdventureSound of(net.kyori.adventure.sound.Sound sound) {
            return new AdventureSound(
                    sound.name().asString(),
                    Presentation.category(sound.source()),
                    sound.volume(),
                    sound.pitch(),
                    sound.seed().orElseGet(Presentation::randomSeed));
        }
    }

    // --- Tab list (ADR-056): one state for the string, BungeeCord and Adventure forms ----------

    private volatile Component tabHeader;
    private volatile Component tabFooter;

    /** Queued after the fields are written and read when it runs: the last write wins. */
    private void sendTabList() {
        AsyncGuard.run(
                server,
                "Player#setPlayerListHeaderFooter",
                () -> {
                    Component header = tabHeader;
                    Component footer = tabFooter;
                    bridge.setTabListComponents(
                            header == null ? null : Presentation.json(header),
                            footer == null ? null : Presentation.json(footer));
                });
    }

    @Override
    public Component playerListHeader() {
        return tabHeader;
    }

    @Override
    public Component playerListFooter() {
        return tabFooter;
    }

    @Override
    public String getPlayerListHeader() {
        return Presentation.toLegacy(tabHeader);
    }

    @Override
    public String getPlayerListFooter() {
        return Presentation.toLegacy(tabFooter);
    }

    private void tabHeaderOnly(Component header) {
        tabHeader = header;
        sendTabList();
    }

    private void tabFooterOnly(Component footer) {
        tabFooter = footer;
        sendTabList();
    }

    private void tabBoth(Component header, Component footer) {
        tabHeader = header;
        tabFooter = footer;
        sendTabList();
    }

    @Override
    public void setPlayerListHeader(String header) {
        tabHeaderOnly(Presentation.fromLegacy(header));
    }

    @Override
    public void setPlayerListFooter(String footer) {
        tabFooterOnly(Presentation.fromLegacy(footer));
    }

    @Override
    public void setPlayerListHeaderFooter(String header, String footer) {
        tabBoth(Presentation.fromLegacy(header), Presentation.fromLegacy(footer));
    }

    @Override
    public void setPlayerListHeaderFooter(
            net.md_5.bungee.api.chat.BaseComponent[] header,
            net.md_5.bungee.api.chat.BaseComponent[] footer) {
        tabBoth(Presentation.component(header), Presentation.component(footer));
    }

    @Override
    public void setPlayerListHeaderFooter(
            net.md_5.bungee.api.chat.BaseComponent header,
            net.md_5.bungee.api.chat.BaseComponent footer) {
        tabBoth(
                header == null ? null : Presentation.component(header),
                footer == null ? null : Presentation.component(footer));
    }

    @Override
    public void sendPlayerListHeader(Component header) {
        tabHeaderOnly(header);
    }

    @Override
    public void sendPlayerListFooter(Component footer) {
        tabFooterOnly(footer);
    }

    @Override
    public void sendPlayerListHeaderAndFooter(Component header, Component footer) {
        tabBoth(header, footer);
    }

    @Override
    public String getPlayerListName() {
        // Paper keeps a component and reads it back as legacy text, which drops trailing codes.
        return bridge.tabListName()
                .map(name ->
                        LegacyComponentSerializer.legacySection()
                                .serialize(
                                        LegacyComponentSerializer.legacySection()
                                                .deserialize(name)))
                .orElse(getName());
    }

    @Override
    public void setPlayerListName(String name) {
        // The player's own name is the default, as in CraftPlayer#setPlayerListName.
        String listed = getName().equals(name) ? null : name;
        AsyncGuard.run(server, "Player#setPlayerListName", () -> bridge.setTabListName(listed));
    }

    private static void validateSpeed(float value) {
        if (value > 1f || value < -1f) {
            throw new IllegalArgumentException("Speed must be between -1 and 1");
        }
    }

    @Override
    public float getWalkSpeed() {
        return bridge.walkSpeed();
    }

    @Override
    public void setWalkSpeed(float value) {
        validateSpeed(value);
        AsyncGuard.run(server, "Player#setWalkSpeed", () -> bridge.setWalkSpeed(value));
    }

    @Override
    public float getFlySpeed() {
        return bridge.flySpeed();
    }

    @Override
    public void setFlySpeed(float value) {
        validateSpeed(value);
        AsyncGuard.run(server, "Player#setFlySpeed", () -> bridge.setFlySpeed(value));
    }

    @Override
    public int getExpCooldown() {
        return bridge.experienceCooldown();
    }

    @Override
    public void setExpCooldown(int ticks) {
        AsyncGuard.run(server, "Player#setExpCooldown", () -> bridge.setExperienceCooldown(ticks));
    }

    @Override
    public float getExp() {
        return bridge.exp();
    }

    @Override
    public void setExp(float exp) {
        if (exp < 0 || exp > 1) {
            throw new IllegalArgumentException(
                    "Experience progress must be between 0.0 and 1.0 (" + exp + ")");
        }
        AsyncGuard.run(server, "Player#setExp", () -> bridge.setExp(exp));
    }

    @Override
    public int getLevel() {
        return bridge.level();
    }

    @Override
    public void setLevel(int level) {
        if (level < 0) {
            throw new IllegalArgumentException(
                    "Experience level must not be negative (" + level + ")");
        }
        AsyncGuard.run(server, "Player#setLevel", () -> bridge.setLevel(level));
    }

    @Override
    public int getTotalExperience() {
        return bridge.totalExperience();
    }

    @Override
    public void setTotalExperience(int exp) {
        if (exp < 0) {
            throw new IllegalArgumentException(
                    "Total experience points must not be negative (" + exp + ")");
        }
        AsyncGuard.run(server, "Player#setTotalExperience", () -> bridge.setTotalExperience(exp));
    }

    @Override
    public void giveExp(int amount, boolean applyMending) {
        AsyncGuard.run(
                server,
                "Player#giveExp",
                () -> bridge.giveExperience(applyMending ? bridge.applyMending(amount) : amount));
    }

    @Override
    public int applyMending(int amount) {
        return server.writeOnMainThread("experience mending", () -> bridge.applyMending(amount));
    }

    @Override
    public void setExhaustion(float value) {
        AsyncGuard.run(server, "Player#setExhaustion", () -> bridge.setExhaustion(value));
    }

    @Override
    public boolean isSneaking() {
        return entityBridge().isSneaking();
    }

    @Override
    public void hidePlayer(Player player) {
        setSeen(player, false);
    }

    @Override
    public void hidePlayer(Plugin plugin, Player player) {
        setSeen(player, false);
    }

    @Override
    public void showPlayer(Player player) {
        setSeen(player, true);
    }

    @Override
    public void showPlayer(Plugin plugin, Player player) {
        setSeen(player, true);
    }

    private void setSeen(Player other, boolean seen) {
        if (other == null) {
            throw new IllegalArgumentException("player");
        }
        PlayerBridge target = server.objects().bridgeOf(other);
        if (other.getUniqueId().equals(getUniqueId()) || target == null) {
            return;
        }
        AsyncGuard.run(server, "Player#hidePlayer", () -> applySeen(other, target, seen));
    }

    /**
     * Paper's {@code CraftPlayer#untrackAndHideEntity} and {@code trackAndShowEntity}: the event
     * follows the change, and only a change (a repeated call, or a viewer who left, is none). The
     * answer is read before the handlers run, so one that hides or shows again sees its own change
     * reported separately.
     */
    private void applySeen(Player other, PlayerBridge target, boolean seen) {
        boolean before = bridge.canSee(target);
        bridge.setCanSee(target, seen);
        if (before == bridge.canSee(target)) {
            return;
        }
        ErisPluginManager manager = server.erisPluginManager();
        if (seen) {
            if (manager.hasListeners(org.bukkit.event.player.PlayerShowEntityEvent.class)) {
                manager.callEvent(
                        new org.bukkit.event.player.PlayerShowEntityEvent(getPlayer(), other));
            }
        } else if (manager.hasListeners(org.bukkit.event.player.PlayerHideEntityEvent.class)) {
            manager.callEvent(
                    new org.bukkit.event.player.PlayerHideEntityEvent(getPlayer(), other));
        }
    }

    @Override
    public boolean canSee(Player other) {
        PlayerBridge target = server.objects().bridgeOf(other);
        return target == null || bridge.canSee(target);
    }

    @Override
    public java.net.InetSocketAddress getAddress() {
        return bridge.address().orElse(null);
    }

    @Override
    public String getLocale() {
        return bridge.locale();
    }

    // The settings the player still has while the events of a change run (ADR-071), else null.
    private dev.brms.eris.bridge.ClientOptions optionsBefore;

    /** Sets what {@link #getClientOption} answers during a change; returns what it answered. */
    dev.brms.eris.bridge.ClientOptions changingOptions(dev.brms.eris.bridge.ClientOptions before) {
        var outer = optionsBefore;
        optionsBefore = before;
        return outer;
    }

    /**
     * Only answered inside {@code PlayerClientOptionsChangeEvent} and {@code
     * PlayerChangedMainHandEvent}, and for the locale; the bridge does not carry the other
     * settings.
     */
    @Override
    @SuppressWarnings("rawtypes") // the stub it overrides is erased
    public Object getClientOption(com.destroystokyo.paper.ClientOption option) {
        var options = optionsBefore;
        if (options == null) {
            return option == com.destroystokyo.paper.ClientOption.LOCALE
                    ? bridge.locale()
                    : super.getClientOption(option);
        }
        Object value;
        // At a login the game applied the new settings already, the locale included.
        if (option == com.destroystokyo.paper.ClientOption.LOCALE) {
            value = options.locale();
        } else if (option == com.destroystokyo.paper.ClientOption.VIEW_DISTANCE) {
            value = options.viewDistance();
        } else if (option == com.destroystokyo.paper.ClientOption.CHAT_VISIBILITY) {
            value = PlayerInputEvents.chat(options.chat());
        } else if (option == com.destroystokyo.paper.ClientOption.CHAT_COLORS_ENABLED) {
            value = options.chatColors();
        } else if (option == com.destroystokyo.paper.ClientOption.SKIN_PARTS) {
            value = PlayerInputEvents.skinParts(options.skinParts());
        } else if (option == com.destroystokyo.paper.ClientOption.MAIN_HAND) {
            value = PlayerInputEvents.mainHand(options.leftHanded());
        } else if (option == com.destroystokyo.paper.ClientOption.ALLOW_SERVER_LISTINGS) {
            value = options.listed();
        } else if (option == com.destroystokyo.paper.ClientOption.TEXT_FILTERING_ENABLED) {
            value = options.textFiltering();
        } else {
            return super.getClientOption(option);
        }
        return value;
    }

    @Override
    public org.bukkit.inventory.MainHand getMainHand() {
        var options = optionsBefore;
        return options == null
                ? super.getMainHand()
                : PlayerInputEvents.mainHand(options.leftHanded());
    }

    /**
     * Paper's {@code Player#locale()}: the language of the client settings, parsed by Adventure,
     * {@code en_US} when it does not parse (Paper 1.21.1 build 133, {@code
     * ServerPlayer#updateOptionsNoEvents}, {@code javap}). The bridge reads the live settings, so a
     * change in the client's options is seen at once, after {@code PlayerLocaleChangeEvent}.
     */
    @Override
    public java.util.Locale locale() {
        java.util.Locale parsed =
                net.kyori.adventure.translation.Translator.parseLocale(bridge.locale());
        return parsed != null ? parsed : java.util.Locale.US;
    }

    /**
     * Paper's {@code CraftPlayer#openBook(ItemStack)}: the same checks and messages (build 133,
     * {@code javap}). Paper swaps the book into the main hand; Eris only sends packets, so the
     * inventory is never written (ADR-022 Amendment H).
     */
    @Override
    public void openBook(org.bukkit.inventory.ItemStack book) {
        if (book == null) {
            throw new IllegalArgumentException("ItemStack cannot be null");
        }
        if (book.getType() != org.bukkit.Material.WRITTEN_BOOK) {
            throw new IllegalArgumentException(
                    "ItemStack Material (" + book.getType() + ") must be Material.WRITTEN_BOOK");
        }
        // Taken now, so that a later change of the stack does not reach a queued call.
        sendBook(server.items().snapshotOf(book));
    }

    /**
     * Paper's {@code PaperAdventure#asItemStack(Book, Locale)} (build 133, {@code javap}): title
     * and author as plain text in the player's locale, the title at most 32 characters. Paper
     * renders the pages with the {@code GlobalTranslator} when it encodes the packet; Eris renders
     * them here.
     */
    @Override
    public void openBook(net.kyori.adventure.inventory.Book book) {
        java.util.Locale locale = locale();
        String title = plain(book.title(), locale);
        if (title.length() > ErisBookMeta.MAX_TITLE) {
            throw new IllegalArgumentException(
                    "Field 'title' has a maximum length of "
                            + ErisBookMeta.MAX_TITLE
                            + " but was passed '"
                            + title
                            + "', which was "
                            + title.length()
                            + " characters long.");
        }
        sendBook(
                ErisBookMeta.written(
                        server,
                        title,
                        plain(book.author(), locale),
                        book.pages().stream()
                                .map(page -> GlobalTranslator.render(page, locale))
                                .toList()));
    }

    /** Also called by the facade's {@code CraftPlayer}, which does not inherit this class. */
    @Override
    public void showBossBar(net.kyori.adventure.bossbar.BossBar bar) {
        java.util.Objects.requireNonNull(bar, "bar");
        AsyncGuard.run(
                server, "Player#showBossBar", () -> server.objects().showBossBar(bridge, bar));
    }

    @Override
    public void hideBossBar(net.kyori.adventure.bossbar.BossBar bar) {
        java.util.Objects.requireNonNull(bar, "bar");
        AsyncGuard.run(
                server, "Player#hideBossBar", () -> server.objects().hideBossBar(bridge, bar));
    }

    @Override
    public Iterable<? extends net.kyori.adventure.bossbar.BossBar> activeBossBars() {
        return server.objects().activeBossBars(bridge.uuid());
    }

    private void sendBook(dev.brms.eris.bridge.ItemSnapshot book) {
        AsyncGuard.run(server, "Player#openBook", () -> bridge.openBook(book));
    }

    private static String plain(Component component, java.util.Locale locale) {
        return PlainTextComponentSerializer.plainText()
                .serialize(GlobalTranslator.render(component, locale));
    }

    @Override
    public void chat(String message) {
        if (message == null) {
            throw new IllegalArgumentException("message");
        }
        AsyncGuard.run(server, "Player#chat", () -> say(message));
    }

    /**
     * Paper's {@code CraftPlayer#chat} hands a slash line to {@code handleCommand}, which fires
     * {@code PlayerCommandPreprocessEvent}; the bridge's command hook covers packets only.
     */
    private void say(String message) {
        if (!message.startsWith("/")
                || !isOnline()
                || !server.erisPluginManager().hasListeners(PlayerCommandPreprocessEvent.class)) {
            bridge.chat(message);
            return;
        }
        PlayerCommandPreprocessEvent event = server.preprocessCommand(this, message);
        if (!event.isCancelled()) {
            // Paper drops one character of what the listeners left, whatever it is.
            bridge.chat("/" + event.getMessage().substring(1));
        }
    }

    @Override
    public void updateCommands() {
        AsyncGuard.run(server, "Player#updateCommands", bridge::updateCommands);
    }

    // Per-player time and weather: Paper keeps an offset and a relative flag on the player.
    private volatile long timeOffset;
    private volatile boolean timeRelative = true;
    private volatile org.bukkit.WeatherType playerWeather;

    @Override
    public void setPlayerTime(long time, boolean relative) {
        this.timeOffset = time;
        this.timeRelative = relative;
        AsyncGuard.run(
                server,
                "Player#setPlayerTime",
                () -> {
                    long day = getWorld().getFullTime();
                    if (relative) {
                        bridge.setClientTime(day + time, false);
                    } else {
                        bridge.setClientTime(day - day % 24000L + time, true);
                    }
                });
    }

    @Override
    public long getPlayerTime() {
        long day = getWorld().getFullTime();
        return timeRelative ? day + timeOffset : day - day % 24000L + timeOffset;
    }

    @Override
    public long getPlayerTimeOffset() {
        return timeOffset;
    }

    @Override
    public boolean isPlayerTimeRelative() {
        return timeRelative;
    }

    @Override
    public void resetPlayerTime() {
        this.timeOffset = 0;
        this.timeRelative = true;
        AsyncGuard.run(server, "Player#resetPlayerTime", bridge::resetClientTime);
    }

    @Override
    public void setPlayerWeather(org.bukkit.WeatherType type) {
        this.playerWeather = type;
        AsyncGuard.run(
                server,
                "Player#setPlayerWeather",
                () -> bridge.setClientWeather(type == org.bukkit.WeatherType.DOWNFALL));
    }

    @Override
    public org.bukkit.WeatherType getPlayerWeather() {
        return playerWeather;
    }

    @Override
    public void resetPlayerWeather() {
        this.playerWeather = null;
        AsyncGuard.run(server, "Player#resetPlayerWeather", bridge::resetClientWeather);
    }

    @Override
    public void setCompassTarget(Location location) {
        if (location == null) {
            throw new IllegalArgumentException("Location cannot be null");
        }
        dev.brms.eris.bridge.LocationRecord target = server.objects().record(location);
        AsyncGuard.run(server, "Player#setCompassTarget", () -> bridge.setCompassTarget(target));
    }

    @Override
    public Location getCompassTarget() {
        return server.objects().location(bridge.compassTarget());
    }

    @Override
    public void setBedSpawnLocation(Location location) {
        setBedSpawnLocation(location, false);
    }

    @Override
    public void setBedSpawnLocation(Location location, boolean force) {
        dev.brms.eris.bridge.LocationRecord at =
                location == null ? null : server.objects().record(location);
        AsyncGuard.run(
                server, "Player#setBedSpawnLocation", () -> bridge.setRespawnPoint(at, force));
    }

    @Override
    public Location getPotentialBedLocation() {
        return getBedSpawnLocation();
    }

    private volatile boolean sleepingIgnored;

    @Override
    public boolean isSleepingIgnored() {
        return sleepingIgnored;
    }

    @Override
    public void setSleepingIgnored(boolean isSleeping) {
        // Kept for the plugin; the game's sleep percentage does not consult it (known difference).
        this.sleepingIgnored = isSleeping;
    }

    private org.bukkit.inventory.InventoryView workstation(
            String menu, String title, Location at, boolean force, org.bukkit.Material block) {
        Location where = at == null ? getLocation() : at;
        if (!force && where.getBlock().getType() != block) {
            return null;
        }
        AsyncGuard.catchOp(server, "player open workstation");
        return bridge.openWorkstation(menu, title) ? getOpenInventory() : null;
    }

    @Override
    public org.bukkit.inventory.InventoryView openWorkbench(Location location, boolean force) {
        return workstation(
                "minecraft:crafting",
                "Crafting",
                location,
                force,
                org.bukkit.Material.CRAFTING_TABLE);
    }

    @Override
    public org.bukkit.inventory.InventoryView openAnvil(Location location, boolean force) {
        return workstation("minecraft:anvil", "Repair", location, force, org.bukkit.Material.ANVIL);
    }

    @Override
    public org.bukkit.inventory.InventoryView openGrindstone(Location location, boolean force) {
        return workstation(
                "minecraft:grindstone",
                "Repair & Disenchant",
                location,
                force,
                org.bukkit.Material.GRINDSTONE);
    }

    @Override
    public org.bukkit.inventory.InventoryView openLoom(Location location, boolean force) {
        return workstation("minecraft:loom", "Loom", location, force, org.bukkit.Material.LOOM);
    }

    @Override
    public org.bukkit.inventory.InventoryView openCartographyTable(
            Location location, boolean force) {
        return workstation(
                "minecraft:cartography_table",
                "Cartography Table",
                location,
                force,
                org.bukkit.Material.CARTOGRAPHY_TABLE);
    }

    @Override
    public org.bukkit.inventory.InventoryView openSmithingTable(Location location, boolean force) {
        return workstation(
                "minecraft:smithing",
                "Upgrade Gear",
                location,
                force,
                org.bukkit.Material.SMITHING_TABLE);
    }

    @Override
    public org.bukkit.inventory.InventoryView openStonecutter(Location location, boolean force) {
        return workstation(
                "minecraft:stonecutter",
                "Stonecutter",
                location,
                force,
                org.bukkit.Material.STONECUTTER);
    }

    // --- Statistics -----------------------------------------------------------------------------

    private static String statisticKey(org.bukkit.Statistic statistic) {
        return "minecraft:" + StatisticKeys.custom(statistic);
    }

    @Override
    public int getStatistic(org.bukkit.Statistic statistic) {
        if (statistic.getType() != org.bukkit.Statistic.Type.UNTYPED) {
            throw new IllegalArgumentException(
                    "Must supply additional paramater for this statistic");
        }
        return bridge.statistic("minecraft:custom", statisticKey(statistic));
    }

    @Override
    public int getStatistic(org.bukkit.Statistic statistic, org.bukkit.Material material) {
        if (statistic == null || material == null) {
            throw new IllegalArgumentException("Statistic and material must not be null");
        }
        org.bukkit.Statistic.Type type = statistic.getType();
        if (type != org.bukkit.Statistic.Type.BLOCK && type != org.bukkit.Statistic.Type.ITEM) {
            throw new IllegalArgumentException("This statistic does not take a Material parameter");
        }
        if (type == org.bukkit.Statistic.Type.BLOCK && !material.isBlock()) {
            throw new IllegalArgumentException("Material " + material + " is not a block");
        }
        if (type == org.bukkit.Statistic.Type.ITEM && !material.isItem()) {
            throw new IllegalArgumentException("Material " + material + " is not an item");
        }
        String statType = StatisticKeys.type(statistic);
        return statType == null ? 0 : bridge.statistic(statType, material.getKey().toString());
    }

    @Override
    public void setStatistic(org.bukkit.Statistic statistic, int newValue) {
        if (statistic.getType() != org.bukkit.Statistic.Type.UNTYPED) {
            throw new IllegalArgumentException(
                    "Must supply additional paramater for this statistic");
        }
        if (newValue < 0) {
            throw new IllegalArgumentException("Value must be greater than or equal to 0");
        }
        AsyncGuard.run(
                server,
                "Player#setStatistic",
                () -> bridge.setStatistic("minecraft:custom", statisticKey(statistic), newValue));
    }

    // --- Spigot ----------------------------------------------------------------------------------

    private void spigotChat(String componentJson) {
        AsyncGuard.run(server, "Player#sendMessage", () -> bridge.sendComponent(componentJson));
    }

    /** The action bar is its own place; every other position is the chat (ADR-056). */
    private void spigotAt(net.md_5.bungee.api.ChatMessageType position, String componentJson) {
        if (position == net.md_5.bungee.api.ChatMessageType.ACTION_BAR) {
            actionBar(componentJson);
        } else {
            spigotChat(componentJson);
        }
    }

    private final Player.Spigot spigot =
            new Player.Spigot() {
                @Override
                public void sendMessage(net.md_5.bungee.api.chat.BaseComponent component) {
                    spigotChat(Presentation.json(component));
                }

                @Override
                public void sendMessage(net.md_5.bungee.api.chat.BaseComponent... components) {
                    spigotChat(Presentation.json(components));
                }

                @Override
                public void sendMessage(
                        UUID sender, net.md_5.bungee.api.chat.BaseComponent component) {
                    sendMessage(component);
                }

                @Override
                public void sendMessage(
                        UUID sender, net.md_5.bungee.api.chat.BaseComponent... components) {
                    sendMessage(components);
                }

                @Override
                public void sendMessage(
                        net.md_5.bungee.api.ChatMessageType position,
                        net.md_5.bungee.api.chat.BaseComponent component) {
                    spigotAt(position, Presentation.json(component));
                }

                @Override
                public void sendMessage(
                        net.md_5.bungee.api.ChatMessageType position,
                        net.md_5.bungee.api.chat.BaseComponent... components) {
                    spigotAt(position, Presentation.json(components));
                }

                @Override
                public void sendMessage(
                        net.md_5.bungee.api.ChatMessageType position,
                        UUID sender,
                        net.md_5.bungee.api.chat.BaseComponent component) {
                    sendMessage(position, component);
                }

                @Override
                public void sendMessage(
                        net.md_5.bungee.api.ChatMessageType position,
                        UUID sender,
                        net.md_5.bungee.api.chat.BaseComponent... components) {
                    sendMessage(position, components);
                }

                @Override
                public java.net.InetSocketAddress getRawAddress() {
                    return bridge.address().orElse(null);
                }

                @Override
                public int getPing() {
                    return bridge.latency();
                }

                /** Not guarded by Paper; off the server thread it runs on the next tick. */
                @Override
                public void respawn() {
                    AsyncGuard.run(server, "Player.Spigot#respawn", bridge::respawn);
                }

                /** As {@code CraftPlayer$2} of build 133: the online players not seen. */
                @Override
                public java.util.Set<Player> getHiddenPlayers() {
                    java.util.Set<Player> hidden = new java.util.HashSet<>();
                    for (Object online : server.getOnlinePlayers()) {
                        Player other = (Player) online;
                        if (!canSee(other)) {
                            hidden.add(other);
                        }
                    }
                    return java.util.Collections.unmodifiableSet(hidden);
                }
            };

    // ADR-072, piece B1: what a player does and the state around it.

    @Override
    public boolean isSprinting() {
        return bridge.isSprinting();
    }

    @Override
    public void setSprinting(boolean sprinting) {
        AsyncGuard.run(server, "Player#setSprinting", () -> bridge.setSprinting(sprinting));
    }

    @Override
    public boolean isBlocking() {
        return bridge.isBlocking();
    }

    @Override
    public boolean isHandRaised() {
        return bridge.itemUse().isPresent();
    }

    /** Paper's fixed look ahead of half a tick. */
    @Override
    public float getAttackCooldown() {
        return bridge.attackStrength(0.5f);
    }

    @Override
    public float getCooledAttackStrength(float adjustTicks) {
        return bridge.attackStrength(adjustTicks);
    }

    @Override
    public float getCooldownPeriod() {
        return bridge.attackPeriod();
    }

    @Override
    public void resetCooldown() {
        AsyncGuard.run(server, "Player#resetCooldown", bridge::resetAttackStrength);
    }

    private static String cooldownKey(org.bukkit.Material material) {
        com.google.common.base.Preconditions.checkArgument(
                material != null, "Material cannot be null");
        com.google.common.base.Preconditions.checkArgument(
                material.isItem(), "Material %s is not an item", material);
        return material.getKey().toString();
    }

    @Override
    public boolean hasCooldown(org.bukkit.Material material) {
        return getCooldown(material) > 0;
    }

    @Override
    public int getCooldown(org.bukkit.Material material) {
        String key = cooldownKey(material);
        return server.readOnMainThread("player item cooldown", () -> bridge.itemCooldown(key));
    }

    @Override
    public void setCooldown(org.bukkit.Material material, int ticks) {
        String key = cooldownKey(material);
        com.google.common.base.Preconditions.checkArgument(
                ticks >= 0, "Cannot have negative cooldown");
        AsyncGuard.run(server, "Player#setCooldown", () -> bridge.setItemCooldown(key, ticks));
    }

    @Override
    public float getExhaustion() {
        return bridge.exhaustion();
    }

    @Override
    public GameMode getPreviousGameMode() {
        return bridge.previousGameMode()
                .map(kind ->
                        switch (kind) {
                            case SURVIVAL -> GameMode.SURVIVAL;
                            case CREATIVE -> GameMode.CREATIVE;
                            case ADVENTURE -> GameMode.ADVENTURE;
                            case SPECTATOR -> GameMode.SPECTATOR;
                        })
                .orElse(null);
    }

    @Override
    public Location getLastDeathLocation() {
        return bridge.lastDeathPoint().map(server.objects()::location).orElse(null);
    }

    @Override
    public void setLastDeathLocation(Location location) {
        dev.brms.eris.bridge.LocationRecord where =
                location == null ? null : server.objects().record(location);
        AsyncGuard.run(
                server, "Player#setLastDeathLocation", () -> bridge.setLastDeathPoint(where));
    }

    @Override
    public int getSleepTicks() {
        return bridge.sleepTicks();
    }

    @Override
    public boolean isDeeplySleeping() {
        return bridge.isSleeping() && bridge.sleepTicks() >= 100;
    }

    @Override
    public Location getBedLocation() {
        dev.brms.eris.bridge.BlockCoord bed = bridge.bed().orElse(null);
        com.google.common.base.Preconditions.checkState(bed != null, "Not sleeping");
        return new Location(getWorld(), bed.x(), bed.y(), bed.z());
    }

    @Override
    public boolean sleep(Location location, boolean force) {
        com.google.common.base.Preconditions.checkArgument(
                location != null, "Location cannot be null");
        com.google.common.base.Preconditions.checkArgument(
                location.getWorld() != null, "Location needs to be in a world");
        com.google.common.base.Preconditions.checkArgument(
                location.getWorld().equals(getWorld()), "Cannot sleep across worlds");
        AsyncGuard.catchOp(server, "player sleep");
        return bridge.sleepAt(
                location.getBlockX(), location.getBlockY(), location.getBlockZ(), force);
    }

    @Override
    public void wakeup(boolean setSpawnLocation) {
        com.google.common.base.Preconditions.checkState(
                bridge.isSleeping(), "Cannot wakeup if not sleeping");
        AsyncGuard.run(server, "HumanEntity#wakeup", () -> bridge.wakeUp(setSpawnLocation));
    }

    @Override
    public org.bukkit.entity.FishHook getFishHook() {
        return server.readOnMainThread(
                "player fishing hook",
                () ->
                        bridge.fishingHook()
                                .map(server.objects()::entity)
                                .map(org.bukkit.entity.FishHook.class::cast)
                                .orElse(null));
    }

    @Override
    public org.bukkit.entity.Entity getSpectatorTarget() {
        return server.readOnMainThread(
                "player spectator target",
                () -> bridge.spectated().map(server.objects()::entity).orElse(null));
    }

    @Override
    public void setSpectatorTarget(org.bukkit.entity.Entity target) {
        com.google.common.base.Preconditions.checkArgument(
                getGameMode() == GameMode.SPECTATOR, "Player must be in spectator mode");
        dev.brms.eris.bridge.EntityBridge entity =
                target == null ? null : ((ErisEntity) target).entityBridge();
        AsyncGuard.run(server, "Player#setSpectatorTarget", () -> bridge.setSpectated(entity));
    }

    @Override
    public void giveExpLevels(int amount) {
        AsyncGuard.run(server, "Player#giveExpLevels", () -> bridge.giveLevels(amount));
    }

    @Override
    public int getExpToLevel() {
        return server.readOnMainThread("player experience", bridge::experienceToNextLevel);
    }

    @Override
    public int getExperiencePointsNeededForNextLevel() {
        return getExpToLevel();
    }

    @Override
    public int calculateTotalExperiencePoints() {
        return totalExperienceOfLevel(getLevel()) + Math.round(getExpToLevel() * getExp());
    }

    /** Paper's formulas, for the game's own curve: a mod with another one is not followed. */
    static int totalExperienceOfLevel(int level) {
        if (level <= 16) {
            return (int) (Math.pow(level, 2) + 6 * level);
        }
        if (level <= 31) {
            return (int) (2.5 * Math.pow(level, 2) - 40.5 * level + 360.0);
        }
        return (int) (4.5 * Math.pow(level, 2) - 162.5 * level + 2220.0);
    }

    static int levelOfExperience(int points) {
        if (points <= 352) {
            return (int) Math.floor(Math.sqrt(points + 9) - 3.0);
        }
        if (points <= 1507) {
            return (int) Math.floor(8.1 + Math.sqrt(0.4 * (points - 195.975)));
        }
        return (int)
                Math.floor(
                        18.055555555555557
                                + Math.sqrt(0.2222222222222222 * (points - 752.9861111111111)));
    }

    @Override
    public void setExperienceLevelAndProgress(int totalExperience) {
        com.google.common.base.Preconditions.checkArgument(
                totalExperience >= 0,
                "Total experience points must not be negative (%s)",
                totalExperience);
        int level = levelOfExperience(totalExperience);
        int rest = totalExperience - totalExperienceOfLevel(level);
        AsyncGuard.run(
                server,
                "Player#setExperienceLevelAndProgress",
                () -> {
                    // The level first: what the next one takes depends on it.
                    bridge.setLevel(level);
                    int next = bridge.experienceToNextLevel();
                    bridge.setExp(next > 0 ? rest / (float) next : 0);
                });
    }

    @Override
    public java.time.Duration getIdleDuration() {
        return java.time.Duration.ofMillis(bridge.idleMillis());
    }

    @Override
    public void resetIdleDuration() {
        AsyncGuard.run(server, "Player#resetIdleDuration", bridge::resetIdle);
    }

    @Override
    public boolean breakBlock(org.bukkit.block.Block block) {
        com.google.common.base.Preconditions.checkArgument(block != null, "Block cannot be null");
        com.google.common.base.Preconditions.checkArgument(
                block.getWorld().equals(getWorld()), "Cannot break blocks across worlds");
        AsyncGuard.catchOp(server, "player break block");
        return bridge.breakBlock(block.getX(), block.getY(), block.getZ());
    }

    @Override
    public boolean dropItem(boolean dropAll) {
        AsyncGuard.catchOp(server, "player drop item");
        return bridge.dropHeld(dropAll);
    }

    /** The bridge cannot tell a connection that closed from a player still listed. */
    @Override
    public boolean isConnected() {
        return isOnline();
    }

    @Override
    public void saveData() {
        AsyncGuard.run(server, "Player#saveData", bridge::saveData);
    }

    @Override
    public void lookAt(
            double x, double y, double z, io.papermc.paper.entity.LookAnchor playerAnchor) {
        com.google.common.base.Preconditions.checkArgument(
                playerAnchor != null, "playerAnchor cannot be null");
        dev.brms.eris.bridge.Vec3d place = new dev.brms.eris.bridge.Vec3d(x, y, z);
        boolean fromEyes = playerAnchor == io.papermc.paper.entity.LookAnchor.EYES;
        AsyncGuard.run(server, "Player#lookAt", () -> bridge.lookAt(place, fromEyes));
    }

    /** A point and not the entity: the client looks where the entity is now. */
    @Override
    public void lookAt(
            org.bukkit.entity.Entity entity,
            io.papermc.paper.entity.LookAnchor playerAnchor,
            io.papermc.paper.entity.LookAnchor entityAnchor) {
        com.google.common.base.Preconditions.checkArgument(entity != null, "entity cannot be null");
        com.google.common.base.Preconditions.checkArgument(
                entityAnchor != null, "entityAnchor cannot be null");
        Location at = entity.getLocation();
        if (entityAnchor == io.papermc.paper.entity.LookAnchor.EYES) {
            // The game's eye height for an entity that says no other.
            at.add(
                    0,
                    entity instanceof org.bukkit.entity.LivingEntity living
                            ? living.getEyeHeight()
                            : entity.getHeight() * 0.85,
                    0);
        }
        lookAt(at.getX(), at.getY(), at.getZ(), playerAnchor);
    }

    @Override
    public void setRespawnLocation(Location location) {
        setRespawnLocation(location, false);
    }

    @Override
    public void setRespawnLocation(Location location, boolean force) {
        dev.brms.eris.bridge.LocationRecord where =
                location == null ? null : server.objects().record(location);
        AsyncGuard.catchOp(server, AsyncGuard.PLAYER_RESPAWN_POINT);
        bridge.setRespawnPoint(where, force);
    }

    @Override
    public int getPing() {
        return bridge.latency();
    }

    @Override
    public Player.Spigot spigot() {
        return spigot;
    }

    /** A player is on a scoreboard by name, not by UUID as other entities. */
    @Override
    public String getScoreboardEntryName() {
        return getName();
    }

    /** The game's own figure for a player. */
    @Override
    public int getMaxFireTicks() {
        return 20;
    }
}
