// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedServer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.logging.Logger;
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
import org.bukkit.plugin.SimpleServicesManager;
import org.bukkit.scheduler.BukkitScheduler;

/**
 * The {@code Server} singleton. It implements what plugins reach during load and enable: identity,
 * players, console, commands, scheduler, plugin manager and services; everything else throws a
 * clear {@link UnsupportedOperationException}.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs; UnsafeValues is deprecated
public final class ErisServer extends UnsupportedServer {

    private static final String BUKKIT_VERSION = "1.21.1-R0.1-SNAPSHOT";

    private final GameBridge bridge;
    private final Logger logger = Logger.getLogger("Minecraft");
    private final ErisUnsafeValues unsafe = new ErisUnsafeValues();
    private final ServicesManager services = new SimpleServicesManager();
    private final ErisConsoleSender console;
    private final SimpleCommandMap commandMap;
    private final Map<UUID, ErisPlayer> players = new ConcurrentHashMap<>();
    private volatile ErisPluginManager pluginManager;
    private volatile ErisScheduler scheduler;

    ErisServer(GameBridge bridge) {
        this.bridge = bridge;
        this.console = new ErisConsoleSender(this, bridge.console());
        this.commandMap = new SimpleCommandMap(this, new HashMap<>());
    }

    void install(ErisPluginManager pluginManager, ErisScheduler scheduler) {
        this.pluginManager = pluginManager;
        this.scheduler = scheduler;
    }

    GameBridge bridge() {
        return bridge;
    }

    /** The Bukkit wrapper of a bridge player, created on first use. */
    ErisPlayer wrap(PlayerBridge player) {
        return players.computeIfAbsent(player.uuid(), id -> new ErisPlayer(this, player));
    }

    /**
     * Wraps any command source: players as {@code Player}, the console as the console and every
     * other source (command block, RCON, a test harness) as a console-like sender of its own, so a
     * reply goes back to whoever ran the command and not to the server log.
     */
    CommandSender wrap(CommandSenderBridge sender) {
        if (sender instanceof PlayerBridge player) {
            return wrap(player);
        }
        return sender == bridge.console() ? console : new ErisConsoleSender(this, sender);
    }

    void forget(UUID uuid) {
        players.remove(uuid);
    }

    boolean isOnline(UUID uuid) {
        return bridge.player(uuid).isPresent();
    }

    @Override
    public String getName() {
        return bridge.serverName();
    }

    @Override
    public String getVersion() {
        return bridge.serverVersion() + " (MC: " + bridge.minecraftVersion() + ")";
    }

    @Override
    public String getBukkitVersion() {
        return BUKKIT_VERSION;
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
    public ServicesManager getServicesManager() {
        return services;
    }

    @Override
    public UnsafeValues getUnsafe() {
        return unsafe;
    }

    @Override
    public ConsoleCommandSender getConsoleSender() {
        return console;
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
            online.add(wrap(player));
        }
        return List.copyOf(online);
    }

    @Override
    public Player getPlayer(UUID id) {
        return bridge.player(id).map(this::wrap).orElse(null);
    }

    @Override
    public Player getPlayerExact(String name) {
        for (PlayerBridge player : bridge.onlinePlayers()) {
            if (player.name().equalsIgnoreCase(name)) {
                return wrap(player);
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
                    best = wrap(player);
                }
            }
        }
        return best;
    }
}
