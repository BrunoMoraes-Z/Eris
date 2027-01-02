// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.BanEntry;
import dev.brms.eris.bridge.BlockRef;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.OfflinePlayerBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.TickStats;
import dev.brms.eris.mc1211.paper.generated.UnsupportedServer;
import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import dev.brms.eris.plugin.boundary.FailureBoundary;
import java.io.File;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.logging.Logger;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.UnsafeValues;
import org.bukkit.World;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.command.CommandException;
import org.bukkit.command.CommandSender;
import org.bukkit.command.ConsoleCommandSender;
import org.bukkit.command.PluginCommand;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.ServerOperator;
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
@SuppressWarnings({
    "unchecked",
    "deprecation",
    "this-escape"
}) // erased stubs; UnsafeValues is deprecated
public class ErisServer extends UnsupportedServer {

    private final GameBridge bridge;
    private final String bukkitVersion = ErisVersions.bukkitVersion();
    private final Logger logger = Logger.getLogger("Minecraft");
    private final ErisUnsafeValues unsafe = new ErisUnsafeValues();
    private final ServicesManager services = new ErisServicesManager(this);
    // Held over read, filter and push of the incoming channels (ADR-037 amendment B.6): without it
    // a
    // slower thread could push an older set last. Declared before the messenger that uses it.
    private final Object incomingChannelsLock = new Object();
    private final PluginMessaging.Messenger messenger =
            new PluginMessaging.Messenger(
                    this::incomingChannelsChanged, this::pluginChannelReserved, logger);
    private final ErisPlayerMetadata playerMetadata = new ErisPlayerMetadata();
    private final MainQueue mainQueue;
    private final PlayerCache playerCache = new PlayerCache();
    private final PendingBans pendingBans = new PendingBans(this);
    // Created on first use: a PermissibleBase reads Bukkit.getServer() when it is built.
    private PermissibleBase entityPermissions;
    private final ErisPermissions permissions;
    private final ErisObjects objects;
    private final ErisItems items = new ErisItems(this);
    private final Blocks blocks = new Blocks(this);
    private final ErisItemFactory itemFactory = new ErisItemFactory(this);
    private final ErisCommandMap commandMap;
    private final ServerSettings settings;
    private final ServerConfigViews views;
    private final ServerAliases aliases;
    private volatile ErisPluginManager pluginManager;

    @SuppressWarnings("removal") // deprecated for removal in the API; plugins still cast to it
    private volatile org.bukkit.plugin.SimplePluginManager simplePluginManager;

    private volatile ErisScheduler scheduler;
    private volatile ErisThreadedSchedulers threaded;

    ErisServer(GameBridge bridge) {
        this(bridge, null);
    }

    /**
     * Public and non-final only so the CraftBukkit facade (ADR-012) can extend it from its own
     * loader; plugins reach the server through {@code org.bukkit.Server}.
     *
     * @param facade creates the player wrappers of the CraftBukkit facade, or null for the plain
     *     Eris classes
     */
    protected ErisServer(GameBridge bridge, CraftFacade facade) {
        this.bridge = bridge;
        ErisServerBuildInfo.identify(bridge.serverVersion());
        this.mainQueue = new MainQueue(bridge.ticks()::isMainThread, logger);
        this.permissions = new ErisPermissions(this, bridge.permissions(), mainQueue);
        this.objects = new ErisObjects(this, bridge, facade);
        this.commandMap = new ErisCommandMap(this);
        this.settings = new ServerSettings(PluginsConfig.file(bridge.serverInfo().pluginsFolder()));
        this.aliases = new ServerAliases(this, settings, logger);
        this.views =
                new ServerConfigViews(
                        settings, () -> getWorlds().stream().map(World::getName).toList(), logger);
        SavedTypes.register();
    }

    @SuppressWarnings("removal")
    void install(ErisPluginManager pluginManager, ErisScheduler scheduler) {
        this.pluginManager = pluginManager;
        this.simplePluginManager = pluginManager.simple();
        this.scheduler = scheduler;
        this.threaded = new ErisThreadedSchedulers(scheduler);
        installed();
    }

    /** Called once the plugin manager and the scheduler exist; the facade keeps both in fields. */
    protected void installed() {}

    GameBridge bridge() {
        return bridge;
    }

    /** Block facts and block data (ADR-022). */
    public Blocks blocks() {
        return blocks;
    }

    @Override
    public org.bukkit.block.data.BlockData createBlockData(org.bukkit.Material material) {
        // Paper answers a NullPointerException for an item that is not a block (build 133).
        java.util.Objects.requireNonNull(material, "material");
        org.bukkit.block.BlockType type = material.asBlockType();
        if (type == null) {
            throw new NullPointerException("Cannot get data for not block " + material);
        }
        return type.createBlockData();
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"}) // the generated stub erases the type argument
    public org.bukkit.block.data.BlockData createBlockData(
            org.bukkit.Material material, java.util.function.Consumer consumer) {
        org.bukkit.block.data.BlockData data = createBlockData(material);
        if (consumer != null) {
            consumer.accept(data);
        }
        return data;
    }

    @Override
    public org.bukkit.block.data.BlockData createBlockData(String data) {
        return blocks.parse(data);
    }

    @Override
    public org.bukkit.block.data.BlockData createBlockData(
            org.bukkit.Material material, String data) {
        if (material == null) {
            return createBlockData(data);
        }
        org.bukkit.block.BlockType type = material.asBlockType();
        if (type == null) {
            throw new NullPointerException("Cannot get data for not block " + material);
        }
        return data == null ? type.createBlockData() : type.createBlockData(data);
    }

    /** Items, stacks and enchantments (ADR-020). */
    public ErisItems items() {
        return items;
    }

    @Override
    public org.bukkit.inventory.ItemFactory getItemFactory() {
        return itemFactory;
    }

    @Override
    public org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder holder, int size) {
        return objects.createInventory(holder, size, "Chest");
    }

    @Override
    public org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder holder, int size, String title) {
        return objects.createInventory(holder, size, title == null ? "Chest" : title);
    }

    @Override
    public org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder holder,
            int size,
            net.kyori.adventure.text.Component title) {
        return objects.createInventory(
                holder, size, title == null ? "Chest" : ErisText.legacy(title));
    }

    @Override
    public org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder holder,
            org.bukkit.event.inventory.InventoryType type) {
        return objects.createInventory(holder, type, null);
    }

    @Override
    public org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder holder,
            org.bukkit.event.inventory.InventoryType type,
            String title) {
        return objects.createInventory(holder, type, title);
    }

    @Override
    public org.bukkit.inventory.Inventory createInventory(
            org.bukkit.inventory.InventoryHolder holder,
            org.bukkit.event.inventory.InventoryType type,
            net.kyori.adventure.text.Component title) {
        Preconditions.checkArgument(
                type.isCreatable(), "Cannot open an inventory of type %s", type);
        return objects.createInventory(holder, type, title == null ? null : ErisText.legacy(title));
    }

    // ---- Boss bars (ADR-053), with the checks of Paper's CraftServer. ----

    @Override
    public org.bukkit.boss.BossBar createBossBar(
            String title,
            org.bukkit.boss.BarColor color,
            org.bukkit.boss.BarStyle style,
            org.bukkit.boss.BarFlag... flags) {
        Set<dev.brms.eris.bridge.BossBarBridge.Flag> set = new HashSet<>();
        for (org.bukkit.boss.BarFlag flag : flags) {
            set.add(ErisBossBar.flag(flag));
        }
        return new ErisBossBar(
                this,
                bridge.bossBars()
                        .create(
                                ErisBossBar.titleJson(title),
                                ErisBossBar.color(color),
                                ErisBossBar.overlay(style),
                                set));
    }

    @Override
    public org.bukkit.boss.KeyedBossBar createBossBar(
            NamespacedKey key,
            String title,
            org.bukkit.boss.BarColor color,
            org.bukkit.boss.BarStyle style,
            org.bukkit.boss.BarFlag... flags) {
        requireArgument(key, "NamespacedKey key cannot be null");
        requireArgument(color, "BarColor key cannot be null");
        requireArgument(style, "BarStyle key cannot be null");
        AsyncGuard.catchOp(this, "boss bar create");
        Set<dev.brms.eris.bridge.BossBarBridge.Flag> set = new HashSet<>();
        for (org.bukkit.boss.BarFlag flag : flags) {
            if (flag != null) {
                set.add(ErisBossBar.flag(flag));
            }
        }
        return new ErisKeyedBossBar(
                this,
                bridge.bossBars()
                        .createKeyed(
                                key.toString(),
                                ErisBossBar.titleJson(title),
                                ErisBossBar.color(color),
                                ErisBossBar.overlay(style),
                                set));
    }

    @Override
    public java.util.Iterator<org.bukkit.boss.KeyedBossBar> getBossBars() {
        return bridge.bossBars().keyed().stream()
                .<org.bukkit.boss.KeyedBossBar>map(bar -> new ErisKeyedBossBar(this, bar))
                .toList()
                .iterator();
    }

    @Override
    public org.bukkit.boss.KeyedBossBar getBossBar(NamespacedKey key) {
        requireArgument(key, "key");
        return bridge.bossBars()
                .keyed(key.toString())
                .map(bar -> new ErisKeyedBossBar(this, bar))
                .orElse(null);
    }

    @Override
    public boolean removeBossBar(NamespacedKey key) {
        requireArgument(key, "key");
        AsyncGuard.catchOp(this, "boss bar remove");
        return bridge.bossBars().removeKeyed(key.toString());
    }

    private static void requireArgument(Object value, String message) {
        if (value == null) {
            throw new IllegalArgumentException(message);
        }
    }

    private volatile boolean stopping;

    /** Called when the binding closes: Bukkit's {@code isStopping} turns true. */
    void markStopping() {
        stopping = true;
    }

    @Override
    public boolean isStopping() {
        return stopping;
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public org.bukkit.Tag getTag(String registry, NamespacedKey tag, Class clazz) {
        if (clazz != org.bukkit.Material.class) {
            return null;
        }
        String registryId =
                org.bukkit.Tag.REGISTRY_ITEMS.equals(registry)
                        ? dev.brms.eris.bridge.ItemBridge.ITEMS
                        : org.bukkit.Tag.REGISTRY_BLOCKS.equals(registry)
                                ? dev.brms.eris.bridge.ItemBridge.BLOCKS
                                : null;
        if (registryId == null) {
            return null;
        }
        return bridge.items()
                .tagValues(registryId, tag.asString())
                .<org.bukkit.Tag>map(values -> new ErisMaterialTag(tag, values))
                .orElse(null);
    }

    /**
     * Paper's {@code CraftServer#getTags} for the block and item registries: every tag, with
     * Paper's {@code Material}-only rule and its {@code IllegalArgumentException} for an unknown
     * registry. The other registries Paper answers (fluids, entity types, game events) stay
     * unsupported.
     */
    @Override
    @SuppressWarnings({"rawtypes", "unchecked"})
    public Iterable getTags(String registry, Class clazz) {
        com.google.common.base.Preconditions.checkArgument(
                registry != null, "registry cannot be null");
        com.google.common.base.Preconditions.checkArgument(
                clazz != null, "Class clazz cannot be null");
        String registryId;
        String kind;
        switch (registry) {
            case org.bukkit.Tag.REGISTRY_BLOCKS -> {
                registryId = dev.brms.eris.bridge.ItemBridge.BLOCKS;
                kind = "Block";
            }
            case org.bukkit.Tag.REGISTRY_ITEMS -> {
                registryId = dev.brms.eris.bridge.ItemBridge.ITEMS;
                kind = "Item";
            }
            case "fluids", "entity_types", "game_events" -> {
                return super.getTags(registry, clazz);
            }
            default -> throw new IllegalArgumentException();
        }
        com.google.common.base.Preconditions.checkArgument(
                clazz == org.bukkit.Material.class,
                "%s namespace (%s) must have material type",
                kind,
                clazz.getName());
        java.util.List<org.bukkit.Tag<org.bukkit.Material>> tags = new java.util.ArrayList<>();
        for (String id : bridge.items().tagKeys(registryId)) {
            NamespacedKey key = NamespacedKey.fromString(id);
            bridge.items()
                    .tagValues(registryId, id)
                    .ifPresent(values -> tags.add(new ErisMaterialTag(key, values)));
        }
        return java.util.List.copyOf(tags);
    }

    /** The enchantment of a key, or null. */
    org.bukkit.enchantments.Enchantment enchantment(String key) {
        return items.enchantment(key);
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

    PlayerCache playerCache() {
        return playerCache;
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
        return simplePluginManager;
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

    io.papermc.paper.threadedregions.scheduler.EntityScheduler entityScheduler(
            org.bukkit.entity.Entity entity) {
        return threaded.entity(entity);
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

    /** The class-transformer switches of {@code processClass}; see {@link ErisUnsafeValues}. */
    void transformerSwitches(boolean legacy, boolean reflection) {
        unsafe.switches(legacy, reflection);
    }

    @Override
    public UnsafeValues getUnsafe() {
        return unsafe;
    }

    @Override
    public ConsoleCommandSender getConsoleSender() {
        return objects.console();
    }

    private final ErisHelpMap helpMap = new ErisHelpMap();

    @Override
    public org.bukkit.help.HelpMap getHelpMap() {
        return helpMap;
    }

    @Override
    public SimpleCommandMap getCommandMap() {
        return commandMap;
    }

    ErisCommandMap simpleCommandMap() {
        return commandMap;
    }

    @Override
    public PluginCommand getPluginCommand(String name) {
        return commandMap.getCommand(name) instanceof PluginCommand command ? command : null;
    }

    @Override
    public java.util.List<org.bukkit.entity.Entity> selectEntities(
            CommandSender sender, String selector) {
        com.google.common.base.Preconditions.checkArgument(
                selector != null, "selector cannot be null");
        com.google.common.base.Preconditions.checkArgument(
                sender != null, "CommandSender sender cannot be null");
        java.util.List<org.bukkit.entity.Entity> found = new java.util.ArrayList<>();
        for (dev.brms.eris.bridge.EntityBridge entity :
                bridge.commands().selectEntities(toBridge(sender), selector)) {
            found.add(objects().entity(entity));
        }
        return found;
    }

    @Override
    public boolean dispatchCommand(CommandSender sender, String commandLine)
            throws CommandException {
        // CraftServer#dispatchCommand (build 133, javap): checkArgument twice, then the async
        // check.
        if (sender == null) {
            throw new IllegalArgumentException("sender cannot be null");
        }
        if (commandLine == null) {
            throw new IllegalArgumentException("commandLine cannot be null");
        }
        if (!isPrimaryThread()) {
            IllegalStateException failure =
                    new IllegalStateException(
                            "Asynchronous Command Dispatched Async: " + commandLine + "!");
            logger.log(
                    java.util.logging.Level.SEVERE,
                    "Thread "
                            + Thread.currentThread().getName()
                            + " failed main thread check: "
                            + failure.getMessage(),
                    failure);
            throw failure;
        }
        // ADR-040 section 6: a machine dispatches only while it is an operator's.
        if (refusesDispatch(sender)) {
            return false;
        }
        // SimpleCommandMap#dispatch: StringUtils.split(line, ' ') drops empty words, the label is
        // lower-cased with Locale.ROOT and a leading slash is not stripped ("/tp" is unknown).
        // A blank line throws on Paper (see below); the exception is matched.
        java.util.List<String> words = new java.util.ArrayList<>();
        for (String word : commandLine.split(" ")) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        if (words.isEmpty()) {
            // Paper's fallback builds the listener first, then reads word 0 of the empty split and
            // fails with the JDK's own exception (observed on build 133 with "" as the line).
            requireMappable(sender);
            throw new ArrayIndexOutOfBoundsException("Index 0 out of bounds for length 0");
        }
        String label = words.get(0).toLowerCase(java.util.Locale.ROOT);
        dev.brms.eris.bridge.CommandOwner owner = bridge.commands().ownerOf(label);
        switch (owner) {
            case VANILLA, MOD -> {
                words.set(0, label);
                return bridge.commands().dispatch(toBridge(sender), String.join(" ", words));
            }
            case PLUGIN -> {
                return commandMap.dispatch(sender, commandLine);
            }
            default -> {
                // A command put in the map whose bridge registration is still queued.
                if (commandMap.rawKnown().get(label) != null) {
                    return commandMap.dispatch(sender, commandLine);
                }
                // As Paper, which throws for an unmappable sender here and parses an unknown line,
                // so UnknownCommandEvent fires for it too (ADR-070).
                dev.brms.eris.bridge.CommandSenderBridge source = toBridge(sender);
                if (pluginManager.hasListeners(
                        org.bukkit.event.command.UnknownCommandEvent.class)) {
                    bridge.commands().dispatch(source, commandLine);
                }
                return false;
            }
        }
    }

    /** Runs a line the game owns as {@code sender} (the wrappers of the command map). */
    boolean dispatchToGame(CommandSender sender, String line) {
        // As in dispatchCommand: the command map is another way to run a line as a machine.
        if (refusesDispatch(sender)) {
            return false;
        }
        return bridge.commands().dispatch(toBridge(sender), line);
    }

    private boolean refusesDispatch(CommandSender sender) {
        if (!MachineGate.refuses(sender)) {
            return false;
        }
        if (sender instanceof ErisMachinePlayer machine) {
            machine.ignored();
        }
        return true;
    }

    private void requireMappable(CommandSender sender) {
        toBridge(sender);
    }

    /**
     * VanillaCommandWrapper#getListener: players, the console, RCON, command blocks, entities the
     * game ran a command as, and proxied senders map; anything else is refused.
     */
    private dev.brms.eris.bridge.CommandSenderBridge toBridge(CommandSender sender) {
        if (sender instanceof ErisPlayer player) {
            return player.bridge();
        }
        if (sender instanceof ErisMachineCommandSender machine) {
            return machine.bridge();
        }
        if (sender instanceof ErisConsoleSender console) {
            return console.bridge();
        }
        if (sender instanceof ErisRconSender rcon) {
            return rcon.bridge();
        }
        if (sender instanceof ErisBlockCommandSender block) {
            return block.bridge();
        }
        if (sender instanceof ErisFeedbackSender feedback) {
            return feedback.bridge();
        }
        if (sender instanceof ErisEntity entity) {
            // ADR-034 Amendment B: a fresh sender from any entity, never remembered.
            try {
                return bridge.commands().senderOf(entity.entityBridge());
            } catch (UnsupportedOperationException unsupported) {
                throw new IllegalArgumentException(
                        "Cannot make " + sender + " a vanilla command listener");
            }
        }
        if (sender instanceof org.bukkit.command.ProxiedCommandSender proxied) {
            return bridge.commands()
                    .proxied(toBridge(proxied.getCaller()), toBridge(proxied.getCallee()));
        }
        throw new IllegalArgumentException("Cannot make " + sender + " a vanilla command listener");
    }

    /**
     * Fires {@code PlayerCommandPreprocessEvent}; main thread. The caller checks for listeners.
     *
     * @param message the command with its leading slash; never logged (ADR-039 section 6)
     */
    PlayerCommandPreprocessEvent preprocessCommand(Player player, String message) {
        PlayerCommandPreprocessEvent event =
                new PlayerCommandPreprocessEvent(player, message, new HashSet<>(online()));
        pluginManager.callEvent(event);
        return event;
    }

    /**
     * The same for a command of a clicked sign, as {@code PlayerSignCommandPreprocessEvent}
     * (ADR-071). Null when the block is not a sign the server knows.
     */
    PlayerCommandPreprocessEvent preprocessSignCommand(
            Player player, String message, BlockRef at, boolean front) {
        Sign sign = SignLeashEvents.sign(this, at);
        if (sign == null) {
            return null;
        }
        PlayerCommandPreprocessEvent event =
                new io.papermc.paper.event.player.PlayerSignCommandPreprocessEvent(
                        player,
                        message,
                        new HashSet<>(online()),
                        sign,
                        front ? Side.FRONT : Side.BACK);
        pluginManager.callEvent(event);
        return event;
    }

    /** What {@code Command#tabComplete} asks before it offers the names of players (ADR-041). */
    @Override
    public boolean suggestPlayerNamesWhenNullTabCompletions() {
        return views.paper()
                .getBoolean("commands.suggest-player-names-when-null-tab-completions", true);
    }

    @Override
    public boolean isPrimaryThread() {
        return bridge.ticks().isMainThread();
    }

    /**
     * The online players. The bridge is a main-thread contract; other threads (async chat, a
     * placeholder parsed on a worker) see the players that have been wrapped, which is every player
     * who joined, because joins always wrap and quits forget.
     */
    private List<Player> online() {
        List<Player> online = new ArrayList<>();
        if (isPrimaryThread()) {
            for (PlayerBridge player : bridge.onlinePlayers()) {
                online.add(objects.player(player));
            }
        } else {
            online.addAll(objects.onlinePlayers());
        }
        return online;
    }

    /** The console and the players online now; built at each call (ADR-056). */
    @Override
    public Iterable<? extends net.kyori.adventure.audience.Audience> audiences() {
        java.util.List<net.kyori.adventure.audience.Audience> all = new java.util.ArrayList<>();
        all.add(getConsoleSender());
        all.addAll(online());
        return all;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Collection getOnlinePlayers() {
        return List.copyOf(online());
    }

    @Override
    public World getWorld(String name) {
        if (name == null) {
            return null;
        }
        return bridge.worlds().byName(name).map(objects::world).orElse(null);
    }

    @Override
    public World getWorld(UUID uid) {
        return uid == null ? null : bridge.worlds().byUuid(uid).map(objects::world).orElse(null);
    }

    @Override
    public World getWorld(net.kyori.adventure.key.Key key) {
        com.google.common.base.Preconditions.checkArgument(key != null, "Key cannot be null");
        return bridge.worlds().byKey(key.asString()).map(objects::world).orElse(null);
    }

    @Override
    public World getWorld(NamespacedKey key) {
        return key == null
                ? null
                : bridge.worlds().byKey(key.toString()).map(objects::world).orElse(null);
    }

    private volatile ErisScoreboardManager scoreboardManager;
    private final java.util.Set<String> difficultyWarned =
            java.util.concurrent.ConcurrentHashMap.newKeySet();

    /**
     * Null until the game has read the saved scoreboard, so a {@code load: STARTUP} plugin gets
     * null, as on Paper (ADR-058).
     */
    @Override
    public org.bukkit.scoreboard.ScoreboardManager getScoreboardManager() {
        return bridge.scoreboards().main().isEmpty() ? null : scoreboards();
    }

    /** The manager, also for the player's scoreboard. */
    ErisScoreboardManager scoreboards() {
        ErisScoreboardManager manager = scoreboardManager;
        if (manager == null) {
            synchronized (criteria) {
                if (scoreboardManager == null) {
                    scoreboardManager = new ErisScoreboardManager(this);
                }
                manager = scoreboardManager;
            }
        }
        return manager;
    }

    /** The criteria that are not statistics, by name. */
    private final java.util.Map<String, ErisCriteria> criteria =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * Reads the game's fixed criteria, once, on the server thread and before any plugin runs: the
     * constants of {@code Criteria} look them up in a static initialiser, which must never wait for
     * another thread (ADR-058).
     */
    void loadScoreboardCriteria() {
        for (var criterion : bridge.scoreboards().fixedCriteria()) {
            criteria.put(criterion.name(), new ErisCriteria(criterion));
        }
    }

    /**
     * The criteria of an objective. A fixed one is the instance the constants of {@code Criteria}
     * hold, as on Paper, so plugins may compare with {@code ==}.
     */
    ErisCriteria criteriaOf(dev.brms.eris.bridge.ScoreCriterion criterion) {
        ErisCriteria fixed = criteria.get(criterion.name());
        return fixed != null ? fixed : new ErisCriteria(criterion);
    }

    /**
     * Paper's {@code CraftCriteria#getFromBukkit}. A name that is not fixed (a statistic) is looked
     * up on the server thread; one the game does not know counts as {@code dummy}.
     */
    @Override
    public org.bukkit.scoreboard.Criteria getScoreboardCriteria(String name) {
        ErisCriteria fixed = criteria.get(name);
        if (fixed != null) {
            return fixed;
        }
        return readOnMainThread(
                        "scoreboard criterion lookup", () -> bridge.scoreboards().criterion(name))
                .map(ErisCriteria::new)
                .orElseGet(() -> new ErisCriteria(name));
    }

    /** One line per world whose plugin asked for a difficulty of its own (ADR-058). */
    void warnSharedDifficulty(dev.brms.eris.bridge.WorldBridge world) {
        if (difficultyWarned.add(world.key())) {
            logger.warning(
                    "The game keeps one difficulty for all dimensions: only the overworld changes"
                            + " it. Ignoring the difficulty set for world "
                            + world.name());
        }
    }

    /** The loaded worlds, the overworld first, as Paper's {@code getWorlds}. */
    @Override
    public List<World> getWorlds() {
        List<World> worlds = new ArrayList<>();
        for (var world : bridge.worlds().list()) {
            worlds.add(objects.world(world));
        }
        return java.util.Collections.unmodifiableList(worlds);
    }

    @Override
    public Player getPlayer(UUID id) {
        if (!isPrimaryThread()) {
            return objects.onlinePlayer(id);
        }
        return bridge.player(id).map(objects::player).orElse(null);
    }

    @Override
    public Player getPlayerExact(String name) {
        for (Player player : online()) {
            if (player.getName().equalsIgnoreCase(name)) {
                return player;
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
        for (Player player : online()) {
            if (player.getName().toLowerCase(Locale.ROOT).startsWith(lower)) {
                int delta = player.getName().length() - name.length();
                if (delta < bestDelta) {
                    bestDelta = delta;
                    best = player;
                }
            }
        }
        return best;
    }

    // --- Server facts ---------------------------------------------------------------------

    @Override
    public boolean getOnlineMode() {
        return bridge.serverInfo().onlineMode();
    }

    @Override
    public org.bukkit.GameMode getDefaultGameMode() {
        return switch (bridge.serverInfo().defaultGameMode()) {
            case CREATIVE -> org.bukkit.GameMode.CREATIVE;
            case ADVENTURE -> org.bukkit.GameMode.ADVENTURE;
            case SPECTATOR -> org.bukkit.GameMode.SPECTATOR;
            case SURVIVAL -> org.bukkit.GameMode.SURVIVAL;
        };
    }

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

    /**
     * The game's spawn protection radius, read live ({@code
     * DedicatedServer#getSpawnProtectionRadius}, the {@code spawn-protection} property), as Paper's
     * {@code CraftServer#getSpawnRadius} does (ADR-022 Amendment C).
     */
    @Override
    public int getSpawnRadius() {
        return bridge.serverInfo().spawnProtectionRadius();
    }

    /**
     * Paper's {@code CraftServer#setSpawnRadius} writes {@code settings.spawn-radius} of {@code
     * bukkit.yml}; Eris keeps the value in {@code [bukkit] spawn-radius} of {@code eris.toml}
     * (ADR-032). It never changes the game's value, so {@link #getSpawnRadius()} keeps answering
     * the game (ADR-022 Amendment C). The write goes through {@link ErisConfigFile#set}, which
     * serialises with every other writer and logs a failure itself.
     */
    @Override
    public void setSpawnRadius(int value) {
        java.nio.file.Path file = PluginsConfig.file(getPluginsFolder().toPath());
        if (file != null) {
            ErisConfigFile.set(
                    file,
                    ErisConfigDefaults.BUKKIT,
                    "spawn-radius",
                    ErisConfigFile.Value.ofInteger(value));
        }
    }

    @Override
    public File getPluginsFolder() {
        return bridge.serverInfo().pluginsFolder().toFile();
    }

    @Override
    public String getUpdateFolder() {
        return settings.string(
                ErisConfigDefaults.BUKKIT,
                "update-folder",
                ErisConfigDefaults.BUKKIT_UPDATE_FOLDER);
    }

    // ---- Bukkit settings served from eris.toml (ADR-032 Amendment A). None changes the game. ----

    @Override
    public boolean getAllowEnd() {
        return settings.bool(
                ErisConfigDefaults.BUKKIT, "allow-end", ErisConfigDefaults.BUKKIT_ALLOW_END);
    }

    /**
     * Paper answers {@code allow-nether} of the running server; read live (ADR-022 Amendment D).
     */
    private volatile ErisServerIcon serverIcon;

    /** Read from {@code server-icon.png} at the first call, then kept, as Paper keeps its own. */
    @Override
    public org.bukkit.util.CachedServerIcon getServerIcon() {
        ErisServerIcon icon = serverIcon;
        if (icon == null) {
            icon = ErisServerIcon.ofDirectory(bridge.serverInfo().worldContainer(), getLogger());
            serverIcon = icon;
        }
        return icon;
    }

    @Override
    public org.bukkit.util.CachedServerIcon loadServerIcon(File file) throws Exception {
        return ErisServerIcon.load(file);
    }

    @Override
    public org.bukkit.util.CachedServerIcon loadServerIcon(java.awt.image.BufferedImage image)
            throws Exception {
        return ErisServerIcon.load(image);
    }

    @Override
    public boolean getAllowNether() {
        return bridge.serverInfo().allowNether();
    }

    /** Minutes, 0 for none; read live from the game (ADR-022 Amendment D). */
    @Override
    public int getIdleTimeout() {
        return bridge.serverInfo().playerIdleTimeout();
    }

    /**
     * Paper's {@code setIdleTimeout} changes the running server only and does not validate the
     * value. The call runs on the main thread: from another thread it is queued and one WARN is
     * logged. Nothing is written to {@code server.properties} or {@code eris.toml}.
     */
    @Override
    public void setIdleTimeout(int threshold) {
        if (isPrimaryThread()) {
            bridge.serverInfo().setPlayerIdleTimeout(threshold);
            return;
        }
        logger.warning(
                "[Eris] Server#setIdleTimeout called off the main thread; it is queued for the"
                        + " next tick");
        mainQueue.execute(() -> bridge.serverInfo().setPlayerIdleTimeout(threshold));
    }

    /** Paper answers -1 behind a proxy flag and {@code settings.connection-throttle} otherwise. */
    @Override
    public long getConnectionThrottle() {
        if (settings.bool(
                        ErisConfigDefaults.PROXY, "bungeecord", ErisConfigDefaults.PROXY_BUNGEECORD)
                || settings.bool(
                        ErisConfigDefaults.PROXY_VELOCITY,
                        "enabled",
                        ErisConfigDefaults.PROXY_VELOCITY_ENABLED)) {
            return -1L;
        }
        return settings.integer(
                ErisConfigDefaults.BUKKIT,
                "connection-throttle",
                ErisConfigDefaults.BUKKIT_CONNECTION_THROTTLE);
    }

    @Override
    public String getShutdownMessage() {
        return settings.string(
                ErisConfigDefaults.BUKKIT,
                "shutdown-message",
                ErisConfigDefaults.BUKKIT_SHUTDOWN_MESSAGE);
    }

    /** Paper: {@code WarningState.value(settings.deprecated-verbose)}. */
    @Override
    public org.bukkit.Warning.WarningState getWarningState() {
        return org.bukkit.Warning.WarningState.value(
                settings.string(
                        ErisConfigDefaults.BUKKIT,
                        "deprecated-verbose",
                        ErisConfigDefaults.BUKKIT_DEPRECATED_VERBOSE));
    }

    /** Paper: the legacy-ampersand text of the MiniMessage {@code messages.no-permission}. */
    @Override
    public String getPermissionMessage() {
        String text =
                settings.string(
                        ErisConfigDefaults.MESSAGES,
                        "no-permission",
                        ErisConfigDefaults.MESSAGES_NO_PERMISSION);
        return LegacyComponentSerializer.legacyAmpersand()
                .serialize(
                        net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                                .deserialize(text));
    }

    private static final String[][] SPAWN_KEYS = {
        {"MONSTER", "monsters", "monster-spawns"},
        {"ANIMAL", "animals", "animal-spawns"},
        {"WATER_ANIMAL", "water-animals", "water-spawns"},
        {"WATER_AMBIENT", "water-ambient", "water-ambient-spawns"},
        {
            "WATER_UNDERGROUND_CREATURE",
            "water-underground-creature",
            "water-underground-creature-spawns"
        },
        {"AXOLOTL", "axolotls", "axolotl-spawns"},
        {"AMBIENT", "ambient", "ambient-spawns"},
    };

    private static final java.util.Map<String, Integer> SPAWN_LIMIT_DEFAULTS =
            java.util.Map.of(
                    "monsters", ErisConfigDefaults.SPAWN_LIMIT_MONSTERS,
                    "animals", ErisConfigDefaults.SPAWN_LIMIT_ANIMALS,
                    "water-animals", ErisConfigDefaults.SPAWN_LIMIT_WATER_ANIMALS,
                    "water-ambient", ErisConfigDefaults.SPAWN_LIMIT_WATER_AMBIENT,
                    "water-underground-creature",
                            ErisConfigDefaults.SPAWN_LIMIT_WATER_UNDERGROUND_CREATURE,
                    "axolotls", ErisConfigDefaults.SPAWN_LIMIT_AXOLOTLS,
                    "ambient", ErisConfigDefaults.SPAWN_LIMIT_AMBIENT);

    private static final java.util.Map<String, Integer> TICKS_PER_DEFAULTS =
            java.util.Map.of(
                    "monster-spawns", ErisConfigDefaults.TICKS_PER_MONSTER_SPAWNS,
                    "animal-spawns", ErisConfigDefaults.TICKS_PER_ANIMAL_SPAWNS,
                    "water-spawns", ErisConfigDefaults.TICKS_PER_WATER_SPAWNS,
                    "water-ambient-spawns", ErisConfigDefaults.TICKS_PER_WATER_AMBIENT_SPAWNS,
                    "water-underground-creature-spawns",
                            ErisConfigDefaults.TICKS_PER_WATER_UNDERGROUND_CREATURE_SPAWNS,
                    "axolotl-spawns", ErisConfigDefaults.TICKS_PER_AXOLOTL_SPAWNS,
                    "ambient-spawns", ErisConfigDefaults.TICKS_PER_AMBIENT_SPAWNS);

    /**
     * The row of {@link #SPAWN_KEYS} of a category; the checks are Paper's ({@code Preconditions}).
     */
    private static String[] spawnRow(org.bukkit.entity.SpawnCategory category, boolean forLimit) {
        if (category == null) {
            throw new IllegalArgumentException("SpawnCategory cannot be null");
        }
        for (String[] row : SPAWN_KEYS) {
            if (row[0].equals(category.name())) {
                return row;
            }
        }
        // Paper's two messages (javap on CraftServer): getSpawnLimit and getTicksPerSpawns differ.
        throw new IllegalArgumentException(
                forLimit
                        ? "SpawnCategory." + category + " does not have a spawn limit."
                        : "SpawnCategory." + category + " are not supported");
    }

    @Override
    public int getSpawnLimit(org.bukkit.entity.SpawnCategory category) {
        String key = spawnRow(category, true)[1];
        return settings.integer(
                ErisConfigDefaults.BUKKIT_SPAWN_LIMITS, key, SPAWN_LIMIT_DEFAULTS.get(key));
    }

    @Override
    public int getTicksPerSpawns(org.bukkit.entity.SpawnCategory category) {
        String key = spawnRow(category, false)[2];
        return settings.integer(
                ErisConfigDefaults.BUKKIT_TICKS_PER, key, TICKS_PER_DEFAULTS.get(key));
    }

    @Override
    public int getMonsterSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.MONSTER);
    }

    @Override
    public int getAnimalSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.ANIMAL);
    }

    @Override
    public int getWaterAnimalSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.WATER_ANIMAL);
    }

    @Override
    public int getWaterAmbientSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.WATER_AMBIENT);
    }

    @Override
    public int getWaterUndergroundCreatureSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.WATER_UNDERGROUND_CREATURE);
    }

    @Override
    public int getAmbientSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.AMBIENT);
    }

    @Override
    public int getTicksPerAnimalSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.ANIMAL);
    }

    @Override
    public int getTicksPerMonsterSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.MONSTER);
    }

    @Override
    public int getTicksPerWaterSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.WATER_ANIMAL);
    }

    @Override
    public int getTicksPerWaterAmbientSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.WATER_AMBIENT);
    }

    @Override
    public int getTicksPerWaterUndergroundCreatureSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.WATER_UNDERGROUND_CREATURE);
    }

    @Override
    public int getTicksPerAmbientSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.AMBIENT);
    }

    /** The settings cache; the binding calls it for the start-up checks. */
    ServerSettings settings() {
        return settings;
    }

    ServerConfigViews views() {
        return views;
    }

    ServerAliases aliases() {
        return aliases;
    }

    boolean permissionsOwnedByMod(String name) {
        return permissions.ownedByMod(name);
    }

    /** Paper: the {@code aliases} section of commands.yml; here {@code [commands.aliases]}. */
    @Override
    public java.util.Map<String, String[]> getCommandAliases() {
        return aliases.aliases();
    }

    /** Re-reads {@code [commands.aliases]} only and registers the aliases again. */
    @Override
    public boolean reloadCommandAliases() {
        return aliases.reload();
    }

    private final Spigot spigotView =
            new Spigot() {
                @Override
                public org.bukkit.configuration.file.YamlConfiguration getConfig() {
                    return views.spigot();
                }

                @Override
                public org.bukkit.configuration.file.YamlConfiguration getBukkitConfig() {
                    return views.bukkit();
                }

                @Override
                public org.bukkit.configuration.file.YamlConfiguration getSpigotConfig() {
                    return views.spigot();
                }

                @Override
                public org.bukkit.configuration.file.YamlConfiguration getPaperConfig() {
                    return views.paper();
                }

                /** As {@code CraftServer$5} of build 133: the online players, not the console. */
                @Override
                public void broadcast(net.md_5.bungee.api.chat.BaseComponent component) {
                    for (Object online : getOnlinePlayers()) {
                        var player = (org.bukkit.entity.Player) online;
                        player.spigot().sendMessage(component);
                    }
                }

                @Override
                public void broadcast(net.md_5.bungee.api.chat.BaseComponent... components) {
                    for (Object online : getOnlinePlayers()) {
                        var player = (org.bukkit.entity.Player) online;
                        player.spigot().sendMessage(components);
                    }
                }

                /** Eris cannot run restart-script across wrappers: a normal stop and one WARN. */
                @Override
                public void restart() {
                    boolean main = isPrimaryThread();
                    logger.warning(
                            "[Eris] Server restart requested by a plugin; Eris stops the server"
                                    + " and does not run restart-script"
                                    + (main ? "" : " (queued to the main thread)"));
                    // Paper's restart may be called from any thread; the stop runs on the main one.
                    mainQueue.execute(() -> {
                        try {
                            dispatchCommand(getConsoleSender(), "stop");
                        } catch (RuntimeException failed) {
                            logger.log(
                                    java.util.logging.Level.WARNING, "[Eris] stop failed", failed);
                        }
                    });
                }
            };

    @Override
    public Spigot spigot() {
        return spigotView;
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

    /** Paper: the first world that holds the entity; no thread guard. */
    @Override
    public org.bukkit.entity.Entity getEntity(UUID uuid) {
        com.google.common.base.Preconditions.checkArgument(uuid != null, "UUID id cannot be null");
        for (var world : bridge.worlds().list()) {
            var found = world.entity(uuid);
            if (found.isPresent()) {
                return objects.entity(found.get());
            }
        }
        return null;
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked", "removal"})
    public org.bukkit.Registry getRegistry(Class type) {
        if (ErisRegistryAccess.hasContent(type)) {
            return io.papermc.paper.registry.RegistryAccess.registryAccess().getRegistry(type);
        }
        // The API's own registries over its enums. RegistryAccess stays lenient (an empty
        // registry); here a silently empty answer would look like a real one.
        if (type == org.bukkit.Art.class) {
            return org.bukkit.Registry.ART;
        } else if (type == org.bukkit.attribute.Attribute.class) {
            return org.bukkit.Registry.ATTRIBUTE;
        } else if (type == org.bukkit.block.Biome.class) {
            return org.bukkit.Registry.BIOME;
        } else if (type == org.bukkit.entity.EntityType.class) {
            return org.bukkit.Registry.ENTITY_TYPE;
        } else if (type == org.bukkit.loot.LootTables.class) {
            return org.bukkit.Registry.LOOT_TABLES;
        } else if (type == org.bukkit.Material.class) {
            return org.bukkit.Registry.MATERIAL;
        } else if (type == org.bukkit.Particle.class) {
            return org.bukkit.Registry.PARTICLE_TYPE;
        } else if (type == org.bukkit.potion.PotionType.class) {
            return org.bukkit.Registry.POTION;
        } else if (type == org.bukkit.Statistic.class) {
            return org.bukkit.Registry.STATISTIC;
        } else if (type == org.bukkit.Sound.class) {
            return org.bukkit.Registry.SOUNDS;
        } else if (type == org.bukkit.Fluid.class) {
            return org.bukkit.Registry.FLUID;
        } else if (type == org.bukkit.entity.memory.MemoryKey.class) {
            return org.bukkit.Registry.MEMORY_MODULE_TYPE;
        }
        throw Unsupported.method("Server#getRegistry(" + type.getSimpleName() + ".class)");
    }

    // ---- Recipes (ADR-069 section 2), with the filters of Paper's CraftServer. ----

    @Override
    public org.bukkit.inventory.Recipe getRecipe(org.bukkit.NamespacedKey recipeKey) {
        Preconditions.checkArgument(recipeKey != null, "NamespacedKey recipeKey cannot be null");
        return bridge.recipes()
                .byKey(recipeKey.toString())
                .map(info -> BukkitRecipes.recipe(this, info))
                .orElse(null);
    }

    /** Only the recipes of the asked material are built: /condense asks once per kind of item. */
    @Override
    public java.util.List<org.bukkit.inventory.Recipe> getRecipesFor(
            org.bukkit.inventory.ItemStack result) {
        Preconditions.checkArgument(result != null, "ItemStack cannot be null");
        java.util.List<org.bukkit.inventory.Recipe> found = new java.util.ArrayList<>();
        for (dev.brms.eris.bridge.RecipeInfo info : bridge.recipes().all()) {
            org.bukkit.Material made =
                    info.result().isEmpty()
                            ? org.bukkit.Material.AIR
                            : items().materialOf(info.result().typeKey());
            if (made != result.getType()) {
                continue;
            }
            org.bukkit.inventory.Recipe recipe = BukkitRecipes.recipe(this, info);
            if (recipe != null
                    && (result.getDurability() == -1
                            || result.getDurability() == recipe.getResult().getDurability())) {
                found.add(recipe);
            }
        }
        return found;
    }

    /** Converted on each step; removing is not supported yet. */
    @Override
    public java.util.Iterator<org.bukkit.inventory.Recipe> recipeIterator() {
        return bridge.recipes().all().stream()
                .map(info -> BukkitRecipes.recipe(this, info))
                .filter(java.util.Objects::nonNull)
                .iterator();
    }

    // Paper is not Folia: its TickThread#isTickThreadFor answers isTickThread for every region.

    @Override
    public boolean isOwnedByCurrentRegion(World world, io.papermc.paper.math.Position position) {
        return isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(
            World world, io.papermc.paper.math.Position position, int squareRadiusChunks) {
        return isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(org.bukkit.Location location) {
        return isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(org.bukkit.Location location, int squareRadiusChunks) {
        return isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(World world, int chunkX, int chunkZ) {
        return isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(
            World world, int chunkX, int chunkZ, int squareRadiusChunks) {
        return isPrimaryThread();
    }

    @Override
    public boolean isOwnedByCurrentRegion(org.bukkit.entity.Entity entity) {
        return isPrimaryThread();
    }

    /** {@code NAME} and {@code PROFILE} are one list, keyed by UUID (ADR-054). */
    @Override
    @SuppressWarnings("rawtypes")
    public org.bukkit.BanList getBanList(io.papermc.paper.ban.BanListType type) {
        com.google.common.base.Preconditions.checkArgument(
                type != null, "BanList.BanType cannot be null");
        return type == io.papermc.paper.ban.BanListType.IP
                ? new ErisIpBanList(this)
                : new ErisProfileBanList(this);
    }

    @Override
    @SuppressWarnings({"rawtypes", "deprecation"})
    public org.bukkit.BanList getBanList(org.bukkit.BanList.Type type) {
        com.google.common.base.Preconditions.checkArgument(
                type != null, "BanList.Type cannot be null");
        return type == org.bukkit.BanList.Type.IP
                ? new ErisIpBanList(this)
                : new ErisProfileBanList(this);
    }

    PendingBans pendingBans() {
        return pendingBans;
    }

    @Override
    public void banIP(String address) {
        com.google.common.base.Preconditions.checkArgument(
                address != null && !address.isBlank(), "Address cannot be null or blank.");
        new ErisIpBanList(this).addBan(address, null, (java.util.Date) null, null);
    }

    @Override
    public void unbanIP(String address) {
        com.google.common.base.Preconditions.checkArgument(
                address != null && !address.isBlank(), "Address cannot be null or blank.");
        new ErisIpBanList(this).pardon(address);
    }

    @Override
    public void banIP(java.net.InetAddress address) {
        com.google.common.base.Preconditions.checkArgument(
                address != null, "Address cannot be null.");
        new ErisIpBanList(this).addBan(address, null, (java.util.Date) null, null);
    }

    @Override
    public void unbanIP(java.net.InetAddress address) {
        com.google.common.base.Preconditions.checkArgument(
                address != null, "Address cannot be null.");
        new ErisIpBanList(this).pardon(address);
    }

    /** Longest wait of an off-thread call for a tick. */
    private static final java.time.Duration MAIN_READ_TIMEOUT = java.time.Duration.ofSeconds(10);

    private static final java.time.Duration BRIEF_READ_TIMEOUT = java.time.Duration.ofMillis(250);

    /**
     * A read that Paper leaves unguarded but that is only safe on the server thread: it runs at
     * once there, and elsewhere the caller waits for the next tick. It never waits once the server
     * is stopping, when no tick follows.
     *
     * @throws IllegalStateException when no tick can answer
     */
    <T> T readOnMainThread(String reason, java.util.function.Supplier<T> read) {
        return onMainThread(reason, read, "", MAIN_READ_TIMEOUT);
    }

    /**
     * {@link #readOnMainThread} for a flag with a cached value: off the main thread it waits only
     * briefly and then, or when no tick can answer, returns {@code cached}.
     */
    <T> T readBrieflyOnMainThread(
            String reason,
            java.util.function.Supplier<T> read,
            java.util.function.Supplier<T> cached) {
        try {
            return onMainThread(reason, read, "", BRIEF_READ_TIMEOUT);
        } catch (IllegalStateException unanswered) {
            if (isPrimaryThread()) {
                throw unanswered;
            }
            return cached.get();
        }
    }

    /**
     * {@link #readOnMainThread} for a change: a caller that gives up does not take it back, and the
     * exception says so.
     */
    <T> T writeOnMainThread(String reason, java.util.function.Supplier<T> write) {
        return onMainThread(
                reason,
                write,
                "; the change stays queued and is still applied on a later tick, unless the server"
                        + " stops first",
                MAIN_READ_TIMEOUT);
    }

    private <T> T onMainThread(
            String reason,
            java.util.function.Supplier<T> action,
            String ifUnanswered,
            java.time.Duration timeout) {
        if (isPrimaryThread()) {
            return action.get();
        }
        if (isStopping()) {
            AsyncGuard.catchOp(this, reason);
        }
        var result = new java.util.concurrent.CompletableFuture<T>();
        mainQueue.execute(() -> {
            try {
                result.complete(action.get());
            } catch (RuntimeException | Error failure) {
                result.completeExceptionally(failure);
            }
        });
        try {
            return result.get(timeout.toMillis(), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted: " + reason + ifUnanswered, interrupted);
        } catch (java.util.concurrent.ExecutionException failure) {
            throw new IllegalStateException("The " + reason + " failed", failure);
        } catch (java.util.concurrent.TimeoutException failure) {
            throw new IllegalStateException(
                    "The server thread did not answer the " + reason + ifUnanswered, failure);
        }
    }

    @Override
    public boolean hasWhitelist() {
        return bridge.serverInfo().whitelistEnforced();
    }

    // --- ADR-072: what the server was started with, and its switches ------------------------

    private dev.brms.eris.bridge.ServerSettings facts() {
        return bridge.serverInfo().settings();
    }

    private Optional<dev.brms.eris.bridge.ResourcePack> serverPack() {
        return facts().resourcePack();
    }

    @Override
    public int getViewDistance() {
        return facts().viewDistance();
    }

    @Override
    public int getSimulationDistance() {
        return facts().simulationDistance();
    }

    @Override
    public String getWorldType() {
        return facts().worldType();
    }

    @Override
    public boolean getGenerateStructures() {
        return facts().generateStructures();
    }

    @Override
    public boolean getAllowFlight() {
        return facts().allowFlight();
    }

    @Override
    public boolean isHardcore() {
        return facts().hardcore();
    }

    @Override
    public boolean getHideOnlinePlayers() {
        return facts().hideOnlinePlayers();
    }

    @Override
    public boolean isLoggingIPs() {
        return facts().logIps();
    }

    @Override
    public boolean isEnforcingSecureProfiles() {
        return facts().secureProfiles();
    }

    @Override
    public boolean isAcceptingTransfers() {
        return facts().acceptsTransfers();
    }

    @Override
    public int getMaxWorldSize() {
        return facts().maxWorldSize();
    }

    @Override
    public List<String> getInitialEnabledPacks() {
        return facts().enabledPacks();
    }

    @Override
    public List<String> getInitialDisabledPacks() {
        return facts().disabledPacks();
    }

    @Override
    public String getResourcePack() {
        return serverPack().map(dev.brms.eris.bridge.ResourcePack::url).orElse("");
    }

    @Override
    public String getResourcePackHash() {
        return serverPack().map(pack -> pack.hash().toUpperCase(Locale.ROOT)).orElse("");
    }

    @Override
    public String getResourcePackPrompt() {
        return serverPack().map(pack -> new ServerPackView(pack).getPrompt()).orElse("");
    }

    @Override
    public boolean isResourcePackRequired() {
        return serverPack().map(dev.brms.eris.bridge.ResourcePack::required).orElse(false);
    }

    @Override
    public org.bukkit.packs.ResourcePack getServerResourcePack() {
        return serverPack().map(ServerPackView::new).orElse(null);
    }

    /** {@code enforce-whitelist}; {@link #hasWhitelist()} is whether the list is on. */
    @Override
    public boolean isWhitelistEnforced() {
        return bridge.serverInfo().kicksUnlisted();
    }

    @Override
    public long[] getTickTimes() {
        return bridge.serverInfo().tickTimes();
    }

    /**
     * As Paper (build 133): {@code white-list} is written to {@code server.properties} and nobody
     * is kicked; only the {@code /whitelist} command kicks. {@code enforce-whitelist}, the limit,
     * the message of the day and the default mode are written to no settings file.
     */
    @Override
    public void setWhitelist(boolean value) {
        AsyncGuard.run(
                this, "Server#setWhitelist", () -> bridge.serverInfo().setWhitelistEnabled(value));
    }

    @Override
    public void setWhitelistEnforced(boolean value) {
        AsyncGuard.run(
                this,
                "Server#setWhitelistEnforced",
                () -> bridge.serverInfo().setKicksUnlisted(value));
    }

    @Override
    public void reloadWhitelist() {
        AsyncGuard.run(this, "Server#reloadWhitelist", () -> bridge.serverInfo().reloadWhitelist());
    }

    @Override
    public void setDefaultGameMode(org.bukkit.GameMode mode) {
        Preconditions.checkArgument(mode != null, "GameMode cannot be null");
        dev.brms.eris.bridge.GameModeKind kind =
                dev.brms.eris.bridge.GameModeKind.valueOf(mode.name());
        AsyncGuard.run(
                this,
                "Server#setDefaultGameMode",
                () -> bridge.serverInfo().setDefaultGameMode(kind));
    }

    @Override
    public void setMotd(String motd) {
        String text = motd == null ? "" : motd; // Paper: null is an empty message
        AsyncGuard.run(this, "Server#setMotd", () -> bridge.serverInfo().setMotd(text));
    }

    /** The game keeps a legacy string: hex colours, hover and click are lost. */
    @Override
    public void motd(Component motd) {
        setMotd(motd == null ? null : LegacyComponentSerializer.legacySection().serialize(motd));
    }

    @Override
    public void setMaxPlayers(int maxPlayers) {
        Preconditions.checkArgument(maxPlayers >= 0, "maxPlayers must be >= 0");
        AsyncGuard.run(
                this, "Server#setMaxPlayers", () -> bridge.serverInfo().setMaxPlayers(maxPlayers));
    }

    /**
     * Off the server thread the caller waits until the files are written, as on Paper ({@code
     * MCUtil#ensureMain} in {@code PlayerList#saveAll}, build 133): a backup reads them next.
     */
    @Override
    public void savePlayers() {
        try {
            writeOnMainThread(
                    "player save",
                    () -> {
                        bridge.serverInfo().savePlayers();
                        return null;
                    });
        } catch (IllegalStateException unanswered) {
            // Paper waits as long as the tick takes; Eris gives up waiting, not saving.
            if (!(unanswered.getCause() instanceof java.util.concurrent.TimeoutException)) {
                throw unanswered;
            }
            logger.warning("[Eris] " + unanswered.getMessage());
        }
    }

    @Override
    public void shutdown() {
        bridge.serverInfo().stop();
    }

    @Override
    public boolean shouldSendChatPreviews() {
        return false;
    }

    @Override
    public Component permissionMessage() {
        return net.kyori.adventure.text.minimessage.MiniMessage.miniMessage()
                .deserialize(
                        settings.string(
                                ErisConfigDefaults.MESSAGES,
                                "no-permission",
                                ErisConfigDefaults.MESSAGES_NO_PERMISSION));
    }

    @Override
    public Component shutdownMessage() {
        String message = getShutdownMessage();
        return message == null ? null : fromLegacy(message);
    }

    @SuppressWarnings("removal")
    private final org.bukkit.packs.DataPackManager dataPacks = ErisDataPacks.bukkit(this);

    private final io.papermc.paper.datapack.DatapackManager datapacks = ErisDataPacks.paper(this);

    @Override
    @SuppressWarnings("removal")
    public org.bukkit.packs.DataPackManager getDataPackManager() {
        return dataPacks;
    }

    @Override
    public io.papermc.paper.datapack.DatapackManager getDatapackManager() {
        return datapacks;
    }

    @Override
    @SuppressWarnings({"rawtypes", "unchecked"}) // the generated stub erases the type argument
    public CommandSender createCommandSender(java.util.function.Consumer consumer) {
        java.util.function.Consumer<? super Component> feedback =
                (java.util.function.Consumer<? super Component>) consumer;
        java.util.Objects.requireNonNull(feedback, "feedback");
        ErisFeedbackSender sender = new ErisFeedbackSender(this, feedback);
        dev.brms.eris.bridge.CommandSenderBridge made =
                bridge.commands()
                        .feedbackSender(sender::receive)
                        .orElseThrow(
                                () -> Unsupported.method("Server#createCommandSender(Consumer)"));
        sender.bridge(made);
        objects.feedbackSender(made, sender);
        return sender;
    }

    @Override
    public Set<String> getIPBans() {
        Set<String> addresses = new LinkedHashSet<>();
        for (BanEntry entry :
                readOnMainThread("ban list read", () -> bridge.serverInfo().bannedIps())) {
            addresses.add(entry.target());
        }
        return addresses;
    }

    // --- Broadcast ------------------------------------------------------------------------

    /** The permission of {@code broadcastMessage}; Bukkit grants it to everyone. */
    private static final String BROADCAST_USERS = "bukkit.broadcast.user";

    @Override
    public int broadcastMessage(String message) {
        if (broadcastHeard()) {
            return announce(fromLegacy(message), BROADCAST_USERS);
        }
        return bridge.serverInfo().broadcast(message);
    }

    @Override
    public int broadcast(String message, String permission) {
        if (broadcastHeard()) {
            return announce(fromLegacy(message), permission);
        }
        return bridge.serverInfo().broadcast(message, permission);
    }

    @Override
    public int broadcast(Component message) {
        if (broadcastHeard()) {
            return announce(message, BROADCAST_USERS);
        }
        return bridge.serverInfo().broadcast(legacy(message));
    }

    @Override
    public int broadcast(Component message, String permission) {
        if (broadcastHeard()) {
            return announce(message, permission);
        }
        return bridge.serverInfo().broadcast(legacy(message), permission);
    }

    private boolean broadcastHeard() {
        return erisPluginManager()
                .hasListeners(org.bukkit.event.server.BroadcastMessageEvent.class);
    }

    /** {@code CraftServer#broadcast}: collect the recipients, ask the plugins, then send. */
    private int announce(Component message, String permission) {
        java.util.Set<org.bukkit.command.CommandSender> recipients =
                new java.util.LinkedHashSet<>();
        recipients.add(getConsoleSender()); // as the game's own broadcast, always
        boolean users = BROADCAST_USERS.equals(permission);
        for (Object online : getOnlinePlayers()) {
            Player player = (Player) online;
            if (users && !player.isPermissionSet(permission) || player.hasPermission(permission)) {
                recipients.add(player);
            }
        }
        org.bukkit.event.server.BroadcastMessageEvent event =
                new org.bukkit.event.server.BroadcastMessageEvent(
                        !isPrimaryThread(), message, recipients);
        erisPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return 0;
        }
        for (org.bukkit.command.CommandSender recipient : recipients) {
            recipient.sendMessage(event.message());
        }
        return recipients.size();
    }

    private static Component fromLegacy(String message) {
        return LegacyComponentSerializer.legacySection().deserialize(message);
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
        return objects.offlinePlayer(id, playerCache.name(id));
    }

    @Override
    public OfflinePlayer getOfflinePlayer(String name) {
        Player online = getPlayerExact(name);
        if (online != null) {
            return online;
        }
        Optional<UUID> owner = currentOwner(name);
        if (owner.isPresent()) {
            return objects.offlinePlayer(owner.get(), playerCache.name(owner.get()));
        }
        Optional<UUID> known = lookUp(name);
        if (known.isPresent()) {
            return objects.unprovenOfflinePlayer(known.get(), playerCache.name(known.get()), name);
        }
        // Paper: a name without a profile gets the offline-mode UUID of that name.
        return objects.unprovenOfflinePlayer(ErisProfileBanList.offlineUuid(name), name, name);
    }

    @Override
    public OfflinePlayer getOfflinePlayerIfCached(String name) {
        Player online = getPlayerExact(name);
        if (online != null) {
            return online;
        }
        Optional<UUID> owner = currentOwner(name);
        if (owner.isPresent()) {
            return objects.offlinePlayer(owner.get(), playerCache.name(owner.get()));
        }
        return lookUp(name)
                .map(uuid -> objects.unprovenOfflinePlayer(uuid, playerCache.name(uuid), name))
                .orElse(null);
    }

    @Override
    public UUID getPlayerUniqueId(String name) {
        Player online = getPlayerExact(name);
        if (online != null) {
            return online.getUniqueId();
        }
        return currentOwner(name).or(() -> lookUp(name)).orElse(null);
    }

    /**
     * The UUID the game can prove holds the name (ADR-054 section 2). Main thread only: anything
     * else found by name, here or in the cache, may be a former holder and is never banned by.
     */
    private Optional<UUID> currentOwner(String name) {
        if (!isPrimaryThread()) {
            return Optional.empty();
        }
        return bridge.profiles()
                .currentOwner(name)
                .map(owner -> {
                    playerCache.name(owner.uuid(), owner.name());
                    return owner.uuid();
                });
    }

    /** A UUID by name: the directory on the main thread (refreshing the cache), else the cache. */
    private Optional<UUID> lookUp(String name) {
        if (isPrimaryThread()) {
            Optional<OfflinePlayerBridge> found = bridge.offlinePlayers().byName(name);
            if (found.isPresent()) {
                playerCache.name(found.get().uuid(), found.get().name().orElse(name));
                return Optional.of(found.get().uuid());
            }
        }
        return playerCache.uuidOf(name);
    }

    @Override
    public OfflinePlayer[] getOfflinePlayers() {
        List<OfflinePlayer> players = new ArrayList<>();
        if (isPrimaryThread()) {
            for (OfflinePlayerBridge player : bridge.offlinePlayers().known()) {
                playerCache.name(player.uuid(), player.name().orElse(null));
                // A connected player's flag was recorded on entry; a data file written during the
                // first session must not overrule it.
                if (objects.onlinePlayer(player.uuid()) == null) {
                    playerCache.of(player.uuid()).played = true;
                }
            }
        }
        for (UUID uuid : playerCache.all()) {
            PlayerCache.Known state = playerCache.peek(uuid);
            if (state != null && (state.played || objects.onlinePlayer(uuid) != null)) {
                players.add(objects.offlinePlayer(uuid, state.name));
            }
        }
        return players.toArray(new OfflinePlayer[0]);
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Set getOperators() {
        Set<OfflinePlayer> operators = new LinkedHashSet<>();
        if (isPrimaryThread()) {
            for (OfflinePlayerBridge player : bridge.offlinePlayers().operators()) {
                playerCache.name(player.uuid(), player.name().orElse(null));
                operators.add(
                        objects.offlinePlayer(player.uuid(), playerCache.name(player.uuid())));
            }
        } else {
            for (UUID uuid : playerCache.all()) {
                if (permissions.isOp(uuid)) {
                    operators.add(objects.offlinePlayer(uuid, playerCache.name(uuid)));
                }
            }
        }
        return operators;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Set getWhitelistedPlayers() {
        Set<OfflinePlayer> listed = new LinkedHashSet<>();
        if (isPrimaryThread()) {
            Set<UUID> now = new java.util.HashSet<>();
            for (OfflinePlayerBridge player : bridge.offlinePlayers().whitelisted()) {
                playerCache.name(player.uuid(), player.name().orElse(null));
                now.add(player.uuid());
            }
            for (UUID uuid : playerCache.all()) {
                playerCache.of(uuid).whitelisted = now.contains(uuid);
            }
            for (UUID uuid : now) {
                playerCache.of(uuid).whitelisted = true;
                listed.add(objects.offlinePlayer(uuid, playerCache.name(uuid)));
            }
        } else {
            for (UUID uuid : playerCache.all()) {
                if (playerCache.of(uuid).whitelisted) {
                    listed.add(objects.offlinePlayer(uuid, playerCache.name(uuid)));
                }
            }
        }
        return listed;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Set getBannedPlayers() {
        Set<OfflinePlayer> banned = new LinkedHashSet<>();
        if (isPrimaryThread()) {
            Set<UUID> now = new java.util.HashSet<>();
            for (OfflinePlayerBridge player : bridge.offlinePlayers().banned()) {
                playerCache.name(player.uuid(), player.name().orElse(null));
                now.add(player.uuid());
            }
            for (UUID uuid : playerCache.all()) {
                playerCache.of(uuid).banned = now.contains(uuid);
            }
            for (UUID uuid : now) {
                playerCache.of(uuid).banned = true;
                banned.add(objects.offlinePlayer(uuid, playerCache.name(uuid)));
            }
        } else {
            for (UUID uuid : playerCache.all()) {
                if (playerCache.of(uuid).banned) {
                    banned.add(objects.offlinePlayer(uuid, playerCache.name(uuid)));
                }
            }
        }
        return banned;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public List matchPlayer(String partial) {
        List<Player> matches = new ArrayList<>();
        String lower = partial.toLowerCase(Locale.ROOT);
        for (Player player : online()) {
            String name = player.getName();
            if (name.equalsIgnoreCase(partial)) {
                return new ArrayList<>(List.of(player));
            }
            if (name.toLowerCase(Locale.ROOT).contains(lower)) {
                matches.add(player);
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
        return objects.profile(null, ErisPlayerProfile.checkName(name));
    }

    @Override
    public PlayerProfile createProfile(UUID id, String name) {
        return objects.profile(id, ErisPlayerProfile.checkName(name));
    }

    @Override
    public PlayerProfile createProfileExact(UUID id, String name) {
        return objects.profile(id, ErisPlayerProfile.checkName(name));
    }

    @Override
    public org.bukkit.profile.PlayerProfile createPlayerProfile(UUID id) {
        return objects.profile(id, null);
    }

    @Override
    public org.bukkit.profile.PlayerProfile createPlayerProfile(String name) {
        return objects.profile(null, ErisPlayerProfile.checkName(name));
    }

    @Override
    public org.bukkit.profile.PlayerProfile createPlayerProfile(UUID id, String name) {
        return objects.profile(id, ErisPlayerProfile.checkName(name));
    }

    // --- Plugin messaging -----------------------------------------------------------------

    @Override
    public Messenger getMessenger() {
        return messenger;
    }

    /** The messenger of the binding, which dispatches the messages the platform delivers. */
    PluginMessaging.Messenger pluginMessenger() {
        return messenger;
    }

    /** Tells the platform which channels plugins listen on (ADR-037); callable from any thread. */
    private void incomingChannelsChanged() {
        synchronized (incomingChannelsLock) {
            try {
                // A channel a mod owns is left out (ADR-037 amendment A); the Messenger warned.
                Set<String> wire = PluginMessaging.toWire(messenger.getIncomingChannels());
                wire.removeIf(this::pluginChannelReserved);
                bridge.pluginMessaging().updateIncomingChannels(wire);
            } catch (RuntimeException failure) {
                logger.log(
                        java.util.logging.Level.WARNING,
                        "Eris could not update the plugin message channels",
                        failure);
            }
        }
    }

    /** Whether the platform owns this wire id; never true before the bridge is set. */
    boolean pluginChannelReserved(String wireChannel) {
        return bridge != null && bridge.pluginMessaging().isReserved(wireChannel);
    }

    private final Set<String> unsentMessages = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** Says once per plugin and channel that a message was not sent (ADR-037 decision 2.5). */
    void pluginMessageNotSent(org.bukkit.plugin.Plugin source, String channel) {
        if (unsentMessages.add(source.getName() + "|" + channel)) {
            logger.log(
                    java.util.logging.Level.INFO,
                    "A plugin message from {0} on {1} was not sent: the client did not register"
                            + " the channel, a mod or the game owns it, the message is too large,"
                            + " or the player was not available (for example while respawning)",
                    new Object[] {source.getName(), channel});
        }
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Set getListeningPluginChannels() {
        Set<String> all = new java.util.HashSet<>();
        for (Player player : online()) {
            all.addAll(player.getListeningPluginChannels());
        }
        return all;
    }

    @Override
    public void sendPluginMessage(org.bukkit.plugin.Plugin source, String channel, byte[] message) {
        StandardMessenger.validatePluginMessage(messenger, source, channel, message);
        for (Player player : online()) {
            player.sendPluginMessage(source, channel, message);
        }
    }

    // --- Server-level plugin cleanup ------------------------------------------------------

    /** What Paper releases when a plugin is disabled: services, channels and metadata. */
    void releasePlugin(org.bukkit.plugin.Plugin plugin) {
        // Marked first: a plugin that failed while it was enabled still says it is enabled.
        released.add(plugin);
        try {
            services.unregisterAll(plugin);
            messenger.unregisterIncomingPluginChannel(plugin);
            messenger.unregisterOutgoingPluginChannel(plugin);
            playerMetadata.removeAll(plugin);
        } finally {
            releaseChunkTickets(plugin);
        }
    }

    /**
     * The last step, as in {@code PaperPluginInstanceManager#disablePlugin}. A direct call on the
     * server thread and during the stop, when a queued task may never run. A plugin disabled from
     * another thread of a running server has its release queued: the game refuses the change there,
     * and the tickets must not stay. No ticket can be added in between.
     */
    private void releaseChunkTickets(org.bukkit.plugin.Plugin plugin) {
        if (isPrimaryThread() || isStopping()) {
            releaseChunkTicketsNow(plugin);
        } else {
            mainQueue.execute(() -> releaseChunkTicketsNow(plugin));
        }
    }

    private void releaseChunkTicketsNow(org.bukkit.plugin.Plugin plugin) {
        for (dev.brms.eris.bridge.WorldBridge world : bridge.worlds().list()) {
            try {
                world.removePluginTickets(plugin.getName());
            } catch (RuntimeException | LinkageError e) {
                logger.log(
                        java.util.logging.Level.SEVERE,
                        "Could not release the chunk tickets of " + plugin.getName(),
                        e);
            }
        }
    }

    /** Whether the plugin may take a chunk ticket: enabled and not yet released. */
    boolean mayHoldTickets(org.bukkit.plugin.Plugin plugin) {
        return plugin.isEnabled() && !released.contains(plugin);
    }

    /** The plugin a ticket owner names, or {@code null} when the name is no longer known. */
    org.bukkit.plugin.Plugin ticketOwner(String name) {
        org.bukkit.plugin.Plugin plugin = erisPluginManager().getPlugin(name);
        return plugin != null && plugin.getName().equals(name) ? plugin : null;
    }

    // By instance: a plugin equals any other of its name. A released instance is never enabled
    // again, the runtime enables only freshly loaded ones.
    private final Set<org.bukkit.plugin.Plugin> released =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    /**
     * The permissions of every entity that is not a player: one shared base, never operator, and
     * {@code setOp} does nothing, as CraftBukkit's {@code CraftEntity}.
     */
    synchronized PermissibleBase entityPermissions() {
        if (entityPermissions == null) {
            entityPermissions =
                    new PermissibleBase(
                            new ServerOperator() {
                                @Override
                                public boolean isOp() {
                                    return false;
                                }

                                @Override
                                public void setOp(boolean value) {}
                            });
        }
        return entityPermissions;
    }
}
