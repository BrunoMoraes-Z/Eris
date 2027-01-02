// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import com.google.common.collect.MapMaker;
import dev.brms.eris.bridge.BlockBridge;
import dev.brms.eris.bridge.CommandBridge;
import dev.brms.eris.bridge.CommandSenderBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.EntityHooks;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.InventoryHooks;
import dev.brms.eris.bridge.ItemBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.MappingsProvider;
import dev.brms.eris.bridge.OfflinePlayerDirectory;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerHooks;
import dev.brms.eris.bridge.ProfileBridge;
import dev.brms.eris.bridge.ServerInfoBridge;
import dev.brms.eris.bridge.TickSource;
import dev.brms.eris.bridge.WorldDirectory;
import dev.brms.eris.bridge.WorldHooks;
import dev.brms.eris.bridge.WorldLifecycle;
import dev.brms.eris.meta.ErisVersion;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.Consumer;
import net.minecraft.SharedConstants;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.core.Holder;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.level.biome.Biome;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.UsernameCache;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The {@link GameBridge} of Minecraft 1.21.1. Created when the server is about to start and only
 * when there are plugins to run; it registers NeoForge listeners in its constructor (the permission
 * service is shared and always installed) and removes them in {@link #close()}.
 *
 * <p>Player wrappers are cached by UUID in a map cleared when the player logs out. A duck interface
 * on {@code ServerPlayer} would need a Mixin and would still hold a stale object after {@code
 * PlayerList.respawn} replaces the {@code ServerPlayer}; the wrappers hold only the UUID and
 * resolve the live player on each call.
 */
public final class ErisGameBridge implements GameBridge {

    private final MinecraftServer server;
    private final System.Logger logger;
    private final Map<UUID, McPlayer> players = new ConcurrentHashMap<>();
    // Mod machines by game object, never by UUID (ADR-040). The value holds the object weakly.
    private final ConcurrentMap<FakePlayer, McMachine> machines =
            new MapMaker().weakKeys().makeMap();
    private final McConsole console;
    private final BrigadierCommands commands;
    private final ServerTicks ticks;
    private final ErisPlayerStateHooks playerStates;
    private final ErisPlayerActionHooks playerActions;
    private final ErisShearFishHooks shearFish;
    private final ErisWearHooks wear;
    private final ErisShotHooks shots;
    private final ErisItemUseHooks itemUse;
    private final ErisEggHooks eggs;
    private final ErisLecternHooks lecterns;
    private final ErisHandItemHooks handItems;
    private final ErisHooks hooks;
    private final ErisWorldHooks worldHooks;
    private final ErisEntityHooks entityHooks;
    private final MoveGate moveGate;
    private final ErisInventoryHooks inventoryHooks;
    private final ItemCodec itemCodec;
    private final McItems items;
    private final McBlocks blocks;
    private final ClientStates clientStates = new ClientStates();
    private final Visibility visibility = new Visibility();
    private final AsyncReads asyncReads;
    private final McPermissions permissions;
    private final McOfflinePlayers offlinePlayers;
    private final McProfiles profiles;
    private final McServerInfo serverInfo;
    private final McWorlds worlds;
    private final McRecipes recipes = new McRecipes(this);
    private final ErisWorldLifecycle worldLifecycle;
    private final ChunkLoads chunkLoads;
    private final McPluginMessaging pluginMessaging;
    private final McBossBars bossBars;
    private final McScoreboards scoreboards;
    private final MappingsProvider mappings;
    private final Consumer<ServerStoppingEvent> stoppingListener = this::onStopping;
    private final Consumer<ServerTickEvent.Post> mirrorListener = this::onTickEnd;
    private final Object mirrorLock = new Object();
    private volatile boolean mirrorListening;
    private volatile boolean stopping;
    private final String minecraftVersion = SharedConstants.getCurrentVersion().getName();

    // Commands of mod blocks, written to the server log while plugins run (ADR-040 section 6).
    private final MachineCommandLog machineCommands;
    private final Consumer<CommandEvent> machineCommandListener;
    private final Consumer<ServerTickEvent.Post> machineCommandTickListener;

    public ErisGameBridge(MinecraftServer server, System.Logger logger) {
        this.server = server;
        this.logger = logger;
        this.mappings = new BootstrapMappings(logger);
        this.console = new McConsole(server);
        this.ticks = new ServerTicks(server);
        this.commands = new BrigadierCommands(server, this::sender);
        commands.entities(this::entity);
        this.playerStates = new ErisPlayerStateHooks(this, logger);
        this.playerActions = new ErisPlayerActionHooks(this, logger);
        this.shearFish = new ErisShearFishHooks(this, logger);
        this.wear = new ErisWearHooks(this, logger);
        this.shots = new ErisShotHooks(this, logger);
        this.itemUse = new ErisItemUseHooks(this, logger);
        this.eggs = new ErisEggHooks(this, logger);
        this.lecterns = new ErisLecternHooks(this, logger);
        this.handItems = new ErisHandItemHooks(this, logger);
        this.hooks = new ErisHooks(this, logger);
        this.worldHooks = new ErisWorldHooks(this, logger);
        this.entityHooks = new ErisEntityHooks(this, worldHooks.lightningHook(), logger);
        this.moveGate = new MoveGate(this, hooks, entityHooks, logger);
        this.itemCodec = new ItemCodec(server);
        this.items = new McItems(this, itemCodec);
        this.inventoryHooks = new ErisInventoryHooks(this, logger);
        this.blocks = new McBlocks(this, logger);
        this.asyncReads = new AsyncReads(server, logger);
        this.permissions = PermissionService.of(server, logger);
        permissions.setAsyncOps(true);
        this.offlinePlayers = new McOfflinePlayers(server, permissions, () -> this);
        this.profiles =
                new McProfiles(
                        server,
                        offlinePlayers,
                        server.getProfileRepository(),
                        this::requireMainThread,
                        new ErisProfileHooks(logger));
        this.serverInfo =
                new McServerInfo(server, permissions, offlinePlayers, this::requireMainThread);
        this.chunkLoads = new ChunkLoads(this);
        this.worlds = new McWorlds(this, worldHooks);
        this.worldLifecycle =
                new ErisWorldLifecycle(
                        server,
                        worlds,
                        worldHooks,
                        serverInfo.worldContainer(),
                        () -> WorldSettings.createWorlds);
        this.pluginMessaging = new McPluginMessaging(this, logger);
        this.bossBars = new McBossBars(this);
        this.scoreboards =
                new McScoreboards(this, () -> worlds.find("minecraft:overworld").isPresent());
        NeoForge.EVENT_BUS.addListener(stoppingListener);
        this.machineCommands = new MachineCommandLog(this, server::getTickCount);
        this.machineCommandListener = machineCommands::command;
        this.machineCommandTickListener = event -> machineCommands.tick();
        // Last: a constructor that throws must leave no Mixin handler behind.
        blocks.hooksImpl().install();
        commands.publishMinecraftNames();
        // LOWEST and without cancelled events: the command that is really about to run (ADR-040).
        NeoForge.EVENT_BUS.addListener(
                EventPriority.LOWEST, false, CommandEvent.class, machineCommandListener);
        NeoForge.EVENT_BUS.addListener(machineCommandTickListener);
    }

    /** Removes every NeoForge listener this bridge registered. */
    public void close() {
        BridgeReentry.reset();
        NeoForge.EVENT_BUS.unregister(machineCommandListener);
        NeoForge.EVENT_BUS.unregister(machineCommandTickListener);
        machineCommands.flush();
        FinalVerdicts.logSummary();
        // Slots, count and counters: nothing may keep an event, level or entity after stop.
        FinalVerdicts.reset();
        dev.brms.eris.mc1211.platform.MoveSupport.release(moveGate);
        pluginMessaging.close();
        hooks.close();
        commands.close();
        ticks.close();
        serverInfo.close();
        profiles.close();
        offlinePlayers.close();
        entityHooks.close();
        playerStates.close();
        playerActions.close();
        shearFish.close();
        wear.close();
        shots.close();
        itemUse.close();
        eggs.close();
        lecterns.close();
        handItems.closeHands();
        worldHooks.close();
        inventoryHooks.unregister();
        blocks.hooksImpl().close();
        blocks.gameplayImpl().close();
        clientStates.close();
        visibility.close();
        dev.brms.eris.mc1211.platform.ScoreboardMixinSupport.reset();
        asyncReads.close();
        stopping = true;
        chunkLoads.drainAll();
        worlds.close();
        NeoForge.EVENT_BUS.unregister(stoppingListener);
        synchronized (mirrorLock) {
            if (mirrorListening) {
                NeoForge.EVENT_BUS.unregister(mirrorListener);
                mirrorListening = false;
            }
        }
        // The permission service outlives the plugins; only the op refresh stops.
        permissions.setAsyncOps(false);
        players.clear();
        machines.clear();
    }

    // Off until protection plugins are asked about machines (ADR-040, track M7). While off, a mod's
    // fake player reaches plugins in events as any player does, so that no plugin behaves
    // differently before the binding delivers machine events the way the design says.
    private volatile boolean machineActors;

    /** Switches the machine objects on in events. Nothing but tests does so before M7. */
    void machineActors(boolean on) {
        machineActors = on;
    }

    boolean machineActors() {
        return machineActors;
    }

    /**
     * The wrapper of a player; with {@link #machineActors} on, the machine object of a mod's fake
     * player (ADR-040).
     */
    PlayerBridge wrap(ServerPlayer player) {
        if (player instanceof FakePlayer fake && machineActors) {
            return machine(fake);
        }
        // get first: the movement gate calls this per hook firing and a capturing lambda allocates.
        McPlayer known = players.get(player.getUUID());
        if (known != null) {
            return known;
        }
        if (departed(player)) {
            // A wrapper stored now would outlive the player and be found by the next session.
            return new McPlayer(this, player, permissions);
        }
        return players.computeIfAbsent(
                player.getUUID(), id -> new McPlayer(this, player, permissions));
    }

    /**
     * Whether this player object is no longer anybody's: it disconnected (also while it quits, when
     * a game or mod call may still reach it after {@link #forget}), was taken out of the world by a
     * logout, or was replaced by a respawn. A player still logging in is none of these.
     *
     * <p>The new object of a respawn matches too until {@code PlayerList#respawn} returns, because
     * only then does the connection point at it. That is harmless: {@link #wrap} finds the stored
     * wrapper first, and without one it stores nothing until the respawn is over.
     */
    private static boolean departed(ServerPlayer player) {
        return player.hasDisconnected()
                || player.getRemovalReason() == Entity.RemovalReason.UNLOADED_WITH_PLAYER
                || player.connection != null && player.connection.player != player;
    }

    /**
     * The wrapper of a player an entity still refers to (the owner of primed TNT), who may have
     * respawned or left since. Unlike {@link #wrap} it never stores: asking about a departed player
     * must not list them as online again.
     */
    PlayerBridge ownerPlayer(ServerPlayer owner) {
        // Before the player list, which would answer the owner of the machine.
        if (owner instanceof FakePlayer fake && machineActors) {
            return machine(fake);
        }
        if (server.isSameThread()) {
            // The player list is a plain map: only the server thread may search it.
            ServerPlayer current = server.getPlayerList().getPlayer(owner.getUUID());
            if (current != null) {
                return wrap(current);
            }
        }
        McPlayer known = players.get(owner.getUUID());
        return known != null ? known : new McPlayer(this, owner, permissions);
    }

    /**
     * The object of a machine, reused while its identity is unchanged. A mod may give one game
     * object another owner between two actions, and then it gets a new one: {@code machine()} is
     * fixed when an object is made.
     */
    McMachine machine(FakePlayer fake) {
        UUID uuid = fake.getUUID();
        String profileName = fake.getGameProfile().getName();
        String ownerName = UsernameCache.getLastKnownUsername(uuid);
        McMachine known = machines.get(fake);
        if (known != null && known.isStill(uuid, profileName, ownerName)) {
            return known;
        }
        McMachine made = new McMachine(this, fake, uuid, profileName, ownerName);
        machines.put(fake, made);
        return made;
    }

    /** Whether the wrapper of this player is stored (tests). */
    boolean hasPlayerWrapper(UUID uuid) {
        return players.containsKey(uuid);
    }

    /** Points the wrapper of a player at the new game object after a respawn. */
    void refreshPlayer(ServerPlayer player) {
        if (player instanceof FakePlayer && machineActors) {
            return; // its UUID may be the one of a player
        }
        McPlayer existing = players.get(player.getUUID());
        // Only the object that is in the player list: a respawn made inside a respawn replaces the
        // outer one's player before the outer one is done.
        if (existing != null && server.getPlayerList().getPlayer(player.getUUID()) == player) {
            existing.refresh(player);
        }
    }

    ErisHooks playerHooks() {
        return hooks;
    }

    /** The world of a loaded level, or null. */
    McWorld worldOf(net.minecraft.server.level.ServerLevel level) {
        return worlds.forLevel(level);
    }

    MinecraftServer server() {
        return server;
    }

    McWorlds mcWorlds() {
        return worlds;
    }

    ChunkLoads chunkLoads() {
        return chunkLoads;
    }

    boolean isStopping() {
        return stopping;
    }

    /**
     * Answers every waiting off-thread read and chunk load and refuses later ones. Called when the
     * server thread will serve no more of them, before the plugins are disabled and their tasks
     * waited for, and again once the server stopped (a crash skips the stopping event).
     */
    public void stopAsyncReads() {
        asyncReads.close();
        chunkLoads.close();
    }

    private final Map<Holder<Biome>, String> biomeKeys = new ConcurrentHashMap<>();

    /**
     * The registry key of a biome, one {@code String} instance per biome (ADR-022 Amendment E):
     * printing a key allocates each time, and callers read it once per cell.
     */
    String biomeKey(Holder<Biome> biome) {
        String known = biomeKeys.get(biome);
        if (known != null) {
            return known;
        }
        // Every biome stored in a chunk is registered; the fallback only covers a generator that
        // answers with a direct holder.
        return biomeKeys.computeIfAbsent(
                biome,
                holder ->
                        holder.unwrapKey()
                                .map(key -> key.location().toString())
                                .orElse("eris:unregistered"));
    }

    /**
     * The second line of the thread contract (ADR-009 decision 2): a mutation off the server thread
     * throws Paper's exception text instead of touching game state.
     */
    void requireMainThread(String operation) {
        if (!server.isSameThread()) {
            throw new IllegalStateException("Asynchronous " + operation + "!");
        }
    }

    void logInfo(String message) {
        logger.log(System.Logger.Level.INFO, message);
    }

    void logFailure(String operation, Throwable failure) {
        logger.log(System.Logger.Level.WARNING, "Eris bridge " + operation + " failed", failure);
    }

    /** Makes this bridge the one the movement gates call (a plugin subscribed to a gate). */
    void useMoveGate() {
        dev.brms.eris.mc1211.platform.MoveSupport.handler(moveGate);
    }

    ErisEntityLifeHooks entityLife() {
        return entityHooks.life();
    }

    boolean entityHooksSuppressed() {
        return entityHooks.suppressed();
    }

    void entityHooksSuppressed(boolean on, Entity entity) {
        entityHooks.suppress(on, entity);
    }

    /** The loaded level of a dimension key. */
    Optional<ServerLevel> levelOf(String key) {
        return worlds.find(key).map(McWorld::levelOrNull);
    }

    /** Server-thread lookup of an entity by UUID: the player list, the hinted world, then all. */
    Entity findEntity(UUID uuid, String worldKeyHint) {
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        if (player != null) {
            return player;
        }
        McWorld hinted = worlds.find(worldKeyHint).orElse(null);
        if (hinted != null && hinted.levelOrNull() != null) {
            Entity found = hinted.levelOrNull().getEntity(uuid);
            if (found != null) {
                return found;
            }
        }
        for (ServerLevel level : server.getAllLevels()) {
            Entity found = level.getEntity(uuid);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /** The bridge object of a game entity: a player wrapper, a living or a plain entity. */
    EntityBridge entity(Entity entity) {
        if (entity instanceof ServerPlayer player) {
            return wrap(player);
        }
        if (entity instanceof net.minecraft.world.entity.projectile.FishingHook hook) {
            return new McFishingHook(this, hook);
        }
        if (entity instanceof LivingEntity living) {
            return new McLivingEntity(this, living);
        }
        return new McEntity(this, entity);
    }

    LivingEntityBridge living(LivingEntity entity) {
        return (LivingEntityBridge) entity(entity);
    }

    /** Starts the end-of-tick entity mirror on the first off-thread request. */
    void ensureMirrorListener() {
        if (mirrorListening) {
            return;
        }
        synchronized (mirrorLock) {
            if (!mirrorListening && !stopping) {
                NeoForge.EVENT_BUS.addListener(mirrorListener);
                mirrorListening = true;
            }
        }
    }

    private void onTickEnd(ServerTickEvent.Post event) {
        long tick = server.getTickCount();
        for (McWorld world : worlds.loadedWorlds()) {
            world.rebuildMirror(tick);
        }
    }

    private void onStopping(ServerStoppingEvent event) {
        stopping = true;
        chunkLoads.drainAll();
    }

    void forget(ServerPlayer player) {
        if (player instanceof FakePlayer && machineActors) {
            return; // its UUID may be the one of a player
        }
        clientStates.forget(player.getUUID());
        hooks.clientPackets().forget(player.getUUID());
        visibility.forgetViewer(player.getUUID());
        McPlayer left = players.remove(player.getUUID());
        if (left != null) {
            left.latency(); // the last value stays after the player left
            left.letGoOfWrapper();
        }
    }

    void forget(UUID uuid) {
        McPlayer left = players.remove(uuid);
        if (left != null) {
            left.letGoOfWrapper();
        }
    }

    /**
     * The bridge sender for a command source: the player, the console or the source itself. A
     * machine gets an object made for this command, which keeps the source (ADR-040 section 6, item
     * 4d).
     */
    public CommandSenderBridge sender(CommandSourceStack source) {
        if (source.getEntity() instanceof ServerPlayer player) {
            if (player instanceof FakePlayer fake && machineActors) {
                return machine(fake).forCommand(fake, source);
            }
            return wrap(player);
        }
        // A plugin's own feedback sender (ADR-072) is answered as itself.
        if (source.source instanceof McFeedbackSender feedback && source.getEntity() == null) {
            return feedback;
        }
        // `/execute as <entity>` keeps the console as the origin but makes the entity the sender.
        return source.source == server && source.getEntity() == null
                ? console
                : new McSender(this, source);
    }

    @Override
    public String serverName() {
        return "Eris";
    }

    @Override
    public String minecraftVersion() {
        return minecraftVersion;
    }

    @Override
    public String serverVersion() {
        return ErisVersion.current().value();
    }

    @Override
    public List<PlayerBridge> onlinePlayers() {
        List<ServerPlayer> online = server.getPlayerList().getPlayers();
        List<PlayerBridge> result = new ArrayList<>(online.size());
        for (ServerPlayer player : online) {
            result.add(wrap(player));
        }
        return result;
    }

    @Override
    public Optional<PlayerBridge> player(UUID uuid) {
        ServerPlayer player = server.getPlayerList().getPlayer(uuid);
        return player == null ? Optional.empty() : Optional.of(wrap(player));
    }

    @Override
    public CommandSenderBridge console() {
        return console;
    }

    /**
     * Shows the plugin commands that shadow a vanilla or mod command, and the {@code minecraft:}
     * names, in {@code dispatcher}. Done by the bridge itself at the end of every reload; public
     * for the in-game tests, which cannot rebuild the live {@code Commands}.
     */
    public void applyCommandOverlays(
            com.mojang.brigadier.CommandDispatcher<net.minecraft.commands.CommandSourceStack>
                    dispatcher) {
        commands.applyOverlays(dispatcher);
    }

    @Override
    public CommandBridge commands() {
        return commands;
    }

    @Override
    public TickSource ticks() {
        return ticks;
    }

    ErisHandItemHooks handItems() {
        return handItems;
    }

    ErisLecternHooks lecterns() {
        return lecterns;
    }

    ErisEggHooks eggs() {
        return eggs;
    }

    ErisWearHooks wear() {
        return wear;
    }

    ErisShotHooks shots() {
        return shots;
    }

    ErisItemUseHooks itemUse() {
        return itemUse;
    }

    ErisShearFishHooks shearFish() {
        return shearFish;
    }

    ErisPlayerActionHooks playerActions() {
        return playerActions;
    }

    /** The game mode, food and health hooks (ADR-043), shared by the player and entity hooks. */
    ErisPlayerStateHooks playerStates() {
        return playerStates;
    }

    /** The bucket hook lives with the other fluid hooks, behind the block hooks. */
    HookPoint<dev.brms.eris.bridge.PlayerBucket> bucketHook() {
        return blocks.hooksImpl().bucket();
    }

    ErisExperienceHooks experienceHooks() {
        return hooks.experience();
    }

    @Override
    public PlayerHooks hooks() {
        return hooks;
    }

    @Override
    public WorldDirectory worlds() {
        return worlds;
    }

    @Override
    public WorldLifecycle worldLifecycle() {
        return worldLifecycle;
    }

    @Override
    public WorldHooks worldHooks() {
        return worldHooks;
    }

    @Override
    public EntityHooks entityHooks() {
        return entityHooks;
    }

    @Override
    public PermissionsBridge permissions() {
        return permissions;
    }

    @Override
    public OfflinePlayerDirectory offlinePlayers() {
        return offlinePlayers;
    }

    @Override
    public ProfileBridge profiles() {
        return profiles;
    }

    @Override
    public ServerInfoBridge serverInfo() {
        return serverInfo;
    }

    @Override
    public ItemBridge items() {
        return items;
    }

    @Override
    public InventoryHooks inventoryHooks() {
        return inventoryHooks;
    }

    @Override
    public BlockBridge blocks() {
        return blocks;
    }

    @Override
    public dev.brms.eris.bridge.PluginMessagingBridge pluginMessaging() {
        return pluginMessaging;
    }

    @Override
    public dev.brms.eris.bridge.RecipeDirectory recipes() {
        return recipes;
    }

    @Override
    public dev.brms.eris.bridge.BossBars bossBars() {
        return bossBars;
    }

    @Override
    public dev.brms.eris.bridge.Scoreboards scoreboards() {
        return scoreboards;
    }

    @Override
    public MappingsProvider mappings() {
        return mappings;
    }

    Visibility visibility() {
        return visibility;
    }

    AsyncReads asyncReads() {
        return asyncReads;
    }

    ClientStates clientStates() {
        return clientStates;
    }

    ErisWorldHooks worldHooksImpl() {
        return worldHooks;
    }

    McBlocks mcBlocks() {
        return blocks;
    }

    /** Delivers the closes still waiting from a chunk promotion, while the plugins are enabled. */
    public void deliverDeferredCloses() {
        inventoryHooks.drainDeferredCloses(null);
    }

    ErisInventoryHooks inventoryHooksImpl() {
        return inventoryHooks;
    }

    /** The item and component converter; main thread. */
    ItemCodec itemCodec() {
        return itemCodec;
    }
}
