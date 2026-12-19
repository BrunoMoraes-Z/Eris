// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import dev.brms.eris.bridge.BanEntry;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.OfflinePlayerBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.TickStats;
import dev.brms.eris.mc1211.paper.generated.UnsupportedServer;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.OfflinePlayer;
import org.bukkit.UnsafeValues;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.entity.Player;
import org.bukkit.plugin.PluginManager;
import org.bukkit.plugin.ServicesManager;
import org.bukkit.plugin.messaging.Messenger;
import org.bukkit.plugin.messaging.StandardMessenger;
import org.bukkit.scheduler.BukkitScheduler;

/**
 * The {@code Server} singleton. It implements what plugins reach during load and enable: identity,
 * players, console, commands, scheduler, plugin manager and services; everything else throws a
 * clear {@link UnsupportedOperationException}.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs; UnsafeValues is deprecated
final class ErisServer extends UnsupportedServer {

    private final GameBridge bridge;
    private final String bukkitVersion = ErisVersions.bukkitVersion();
    private final Logger logger = Logger.getLogger("Minecraft");
    private final ErisUnsafeValues unsafe = new ErisUnsafeValues();
    private final ServicesManager services = new ErisServicesManager(this);
    private final Messenger messenger = new StandardMessenger();
    private final ErisPlayerMetadata playerMetadata = new ErisPlayerMetadata();
    private final MainQueue mainQueue;
    private final ErisPermissions permissions;
    private final ErisObjects objects;
    private final SimpleCommandMap commandMap;
    private volatile ErisPluginManager pluginManager;
    private volatile ErisScheduler scheduler;
    private volatile ErisThreadedSchedulers threaded;

    ErisServer(GameBridge bridge) {
        this.bridge = bridge;
        ErisServerBuildInfo.identify(bridge.serverVersion());
        this.mainQueue = new MainQueue(bridge.ticks()::isMainThread, logger);
        this.permissions = new ErisPermissions(this, bridge.permissions(), mainQueue);
        this.objects = new ErisObjects(this, bridge);
        this.commandMap = new SimpleCommandMap(this, new HashMap<>());
    }

    void install(ErisPluginManager pluginManager, ErisScheduler scheduler) {
        this.pluginManager = pluginManager;
        this.scheduler = scheduler;
        this.threaded = new ErisThreadedSchedulers(scheduler);
    }

    GameBridge bridge() {
        return bridge;
    }

    /** The factory of every Bukkit object (G2). */
    ErisObjects objects() {
        return objects;
    }

    boolean isOnline(UUID uuid) {
        // The game is a main-thread contract; other threads see the players already wrapped.
        return isPrimaryThread()
                ? bridge.player(uuid).isPresent()
                : objects.onlinePlayer(uuid) != null;
    }

    ErisPermissions permissions() {
        return permissions;
    }

    /** Work that must run on the main thread: now when already there, else on the next tick. */
    MainQueue mainQueue() {
        return mainQueue;
    }

    ErisPlayerMetadata playerMetadata() {
        return playerMetadata;
    }

    ErisPluginManager erisPluginManager() {
        return pluginManager;
    }

    FailureBoundary pluginBoundary(org.bukkit.plugin.Plugin plugin) {
        return pluginManager.boundaryOf(plugin);
    }

    @Override
    public String getName() {
        return bridge.serverName();
    }

    @Override
    public String getVersion() {
        return ErisVersions.serverVersion(bridge.minecraftVersion());
    }

    @Override
    public String getBukkitVersion() {
        return bukkitVersion;
    }

    @Override
    public int getCurrentTick() {
        return (int) bridge.ticks().currentTick();
    }

    @Override
    public String getMinecraftVersion() {
        return bridge.minecraftVersion();
    }

    @Override
    public Logger getLogger() {
        return logger;
    }

    @Override
    public PluginManager getPluginManager() {
        return pluginManager;
    }

    @Override
    public BukkitScheduler getScheduler() {
        return scheduler;
    }

    @Override
    public io.papermc.paper.threadedregions.scheduler.GlobalRegionScheduler
            getGlobalRegionScheduler() {
        return threaded.global();
    }

    @Override
    public io.papermc.paper.threadedregions.scheduler.RegionScheduler getRegionScheduler() {
        return threaded.region();
    }

    @Override
    public io.papermc.paper.threadedregions.scheduler.AsyncScheduler getAsyncScheduler() {
        return threaded.async();
    }

    @Override
    public ServicesManager getServicesManager() {
        return services;
    }

    @Override
    public UnsafeValues getUnsafe() {
        return unsafe;
    }

    @Override
    public ConsoleCommandSender getConsoleSender() {
        return objects.console();
    }

    @Override
    public CommandMap getCommandMap() {
        return commandMap;
    }

    SimpleCommandMap simpleCommandMap() {
        return commandMap;
    }

    @Override
    public PluginCommand getPluginCommand(String name) {
        return commandMap.getCommand(name) instanceof PluginCommand command ? command : null;
    }

    @Override
    public boolean dispatchCommand(CommandSender sender, String commandLine)
            throws CommandException {
        return commandMap.dispatch(sender, commandLine);
    }

    @Override
    public boolean isPrimaryThread() {
        return bridge.ticks().isMainThread();
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Collection getOnlinePlayers() {
        List<Player> online = new ArrayList<>();
        for (PlayerBridge player : bridge.onlinePlayers()) {
            online.add(objects.player(player));
        }
        return List.copyOf(online);
    }

    @Override
    public Player getPlayer(UUID id) {
        return bridge.player(id).map(objects::player).orElse(null);
    }

    @Override
    public Player getPlayerExact(String name) {
        for (PlayerBridge player : bridge.onlinePlayers()) {
            if (player.name().equalsIgnoreCase(name)) {
                return objects.player(player);
            }
        }
        return null;
    }

    @Override
    public Player getPlayer(String name) {
        Player exact = getPlayerExact(name);
        if (exact != null) {
            return exact;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        Player best = null;
        int bestDelta = Integer.MAX_VALUE;
        for (PlayerBridge player : bridge.onlinePlayers()) {
            if (player.name().toLowerCase(Locale.ROOT).startsWith(lower)) {
                int delta = player.name().length() - name.length();
                if (delta < bestDelta) {
                    bestDelta = delta;
                    best = objects.player(player);
                }
            }
        }
        return best;
    }

    // --- Server facts ---------------------------------------------------------------------

    @Override
    public int getMaxPlayers() {
        return bridge.serverInfo().maxPlayers();
    }

    @Override
    public String getMotd() {
        return bridge.serverInfo().motd();
    }

    @Override
    public Component motd() {
        return LegacyComponentSerializer.legacySection().deserialize(getMotd());
    }

    @Override
    public String getIp() {
        return bridge.serverInfo().ip();
    }

    @Override
    public int getPort() {
        return bridge.serverInfo().port();
    }

    @Override
    public File getWorldContainer() {
        return bridge.serverInfo().worldContainer().toFile();
    }

    @Override
    public File getPluginsFolder() {
        return bridge.serverInfo().pluginsFolder().toFile();
    }

    @Override
    public String getUpdateFolder() {
        return "update";
    }

    @Override
    public File getUpdateFolderFile() {
        return new File(getPluginsFolder(), getUpdateFolder());
    }

    @Override
    public double[] getTPS() {
        TickStats stats = bridge.serverInfo().tickStats();
        return new double[] {stats.tps1(), stats.tps5(), stats.tps15()};
    }

    @Override
    public double getAverageTickTime() {
        return bridge.serverInfo().tickStats().mspt();
    }

    @Override
    public boolean hasWhitelist() {
        return bridge.serverInfo().whitelistEnforced();
    }

    @Override
    public Set<String> getIPBans() {
        Set<String> addresses = new LinkedHashSet<>();
        for (BanEntry entry : bridge.serverInfo().bannedIps()) {
            addresses.add(entry.target());
        }
        return addresses;
    }

    // --- Broadcast ------------------------------------------------------------------------

    @Override
    public int broadcastMessage(String message) {
        return bridge.serverInfo().broadcast(message);
    }

    @Override
    public int broadcast(String message, String permission) {
        return bridge.serverInfo().broadcast(message, permission);
    }

    @Override
    public int broadcast(Component message) {
        return bridge.serverInfo().broadcast(legacy(message));
    }

    @Override
    public int broadcast(Component message, String permission) {
        return bridge.serverInfo().broadcast(legacy(message), permission);
    }

    private static String legacy(Component message) {
        return LegacyComponentSerializer.builder()
                .character('\u00a7')
                .hexColors()
                .useUnusualXRepeatedCharacterHexFormat()
                .build()
                .serialize(message);
    }

    // --- Players that may be offline ------------------------------------------------------

    @Override
    public OfflinePlayer getOfflinePlayer(UUID id) {
        return objects.offlinePlayer(id, null);
    }

    @Override
    public OfflinePlayer getOfflinePlayer(String name) {
        Player online = getPlayerExact(name);
        if (online != null) {
            return online;
        }
        Optional<OfflinePlayerBridge> known = bridge.offlinePlayers().byName(name);
        if (known.isPresent()) {
            return objects.offlinePlayer(known.get().uuid(), known.get().name().orElse(name));
        }
        // Paper: a name without a profile gets the offline-mode UUID of that name.
        UUID offline =
                UUID.nameUUIDFromBytes(
                        ("OfflinePlayer:" + name)
                                .getBytes(java.nio.charset.StandardCharsets.UTF_8));
        return objects.offlinePlayer(offline, name);
    }

    @Override
    public OfflinePlayer getOfflinePlayerIfCached(String name) {
        Player online = getPlayerExact(name);
        if (online != null) {
            return online;
        }
        return bridge.offlinePlayers()
                .byName(name)
                .map(player -> objects.offlinePlayer(player.uuid(), player.name().orElse(name)))
                .orElse(null);
    }

    @Override
    public UUID getPlayerUniqueId(String name) {
        Player online = getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        return bridge.offlinePlayers().byName(name).map(OfflinePlayerBridge::uuid).orElse(null);
    }

    @Override
    public OfflinePlayer[] getOfflinePlayers() {
        return wrap(bridge.offlinePlayers().known()).toArray(new OfflinePlayer[0]);
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Set getOperators() {
        return new LinkedHashSet<>(wrap(bridge.offlinePlayers().operators()));
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Set getWhitelistedPlayers() {
        return new LinkedHashSet<>(wrap(bridge.offlinePlayers().whitelisted()));
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Set getBannedPlayers() {
        return new LinkedHashSet<>(wrap(bridge.offlinePlayers().banned()));
    }

    private List<OfflinePlayer> wrap(List<OfflinePlayerBridge> players) {
        List<OfflinePlayer> wrapped = new ArrayList<>(players.size());
        for (OfflinePlayerBridge player : players) {
            wrapped.add(objects.offlinePlayer(player.uuid(), player.name().orElse(null)));
        }
        return wrapped;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List matchPlayer(String partial) {
        List<Player> matches = new ArrayList<>();
        String lower = partial.toLowerCase(Locale.ROOT);
        for (PlayerBridge player : bridge.onlinePlayers()) {
            String name = player.name();
            if (name.equalsIgnoreCase(partial)) {
                return new ArrayList<>(List.of(objects.player(player)));
            }
            if (name.toLowerCase(Locale.ROOT).contains(lower)) {
                matches.add(objects.player(player));
            }
        }
        return matches;
    }

    // --- Profiles -------------------------------------------------------------------------

    @Override
    public PlayerProfile createProfile(UUID id) {
        return objects.profile(id, null);
    }

    @Override
    public PlayerProfile createProfile(String name) {
        return objects.profile(null, name);
    }

    @Override
    public PlayerProfile createProfile(UUID id, String name) {
        return objects.profile(id, name);
    }

    @Override
    public PlayerProfile createProfileExact(UUID id, String name) {
        return objects.profile(id, name);
    }

    @Override
    public org.bukkit.profile.PlayerProfile createPlayerProfile(UUID id) {
        return objects.profile(id, null);
    }

    @Override
    public org.bukkit.profile.PlayerProfile createPlayerProfile(String name) {
        return objects.profile(null, name);
    }

    @Override
    public org.bukkit.profile.PlayerProfile createPlayerProfile(UUID id, String name) {
        return objects.profile(id, name);
    }

    // --- Plugin messaging -----------------------------------------------------------------

    @Override
    public Messenger getMessenger() {
        return messenger;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Set getListeningPluginChannels() {
        return Set.of();
    }

    @Override
    public void sendPluginMessage(org.bukkit.plugin.Plugin source, String channel, byte[] message) {
        StandardMessenger.validatePluginMessage(messenger, source, channel, message);
        for (PlayerBridge player : bridge.onlinePlayers()) {
            objects.player(player).sendPluginMessage(source, channel, message);
        }
    }

    // --- Server-level plugin cleanup ------------------------------------------------------

    /** What Paper releases when a plugin is disabled: services, channels and metadata. */
    void releasePlugin(org.bukkit.plugin.Plugin plugin) {
        services.unregisterAll(plugin);
        messenger.unregisterIncomingPluginChannel(plugin);
        messenger.unregisterOutgoingPluginChannel(plugin);
        playerMetadata.removeAll(plugin);
    }
}
