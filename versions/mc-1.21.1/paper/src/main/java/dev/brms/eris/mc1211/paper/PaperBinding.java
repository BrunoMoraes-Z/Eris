// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityDeath;
import dev.brms.eris.bridge.EntitySpawn;
import dev.brms.eris.bridge.EntityTeleport;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.PlayerChangedWorld;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.PlayerRespawn;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.WorldLoad;
import dev.brms.eris.bridge.WorldUnload;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.PluginRuntime;
import dev.brms.eris.plugin.event.EventBus;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.ServiceLoader;
import java.util.Set;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityDeathEvent;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.event.entity.EntityTeleportEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.event.world.WorldUnloadEvent;

/**
 * Composition root of the Paper binding: wires the runtime, the Bukkit objects and the bridge
 * hooks, then loads and enables the plugins found in a directory. The platform creates one of these
 * only when there is at least one plugin to run, so a mods-only server never touches this module.
 */
public final class PaperBinding implements AutoCloseable {

    private static final int ASYNC_THREADS =
            Math.max(2, Runtime.getRuntime().availableProcessors() / 2);
    private static final int ASYNC_QUEUE = 4096;

    private final Path pluginsDirectory;
    private final ErisServer server;
    private final ErisPluginManager manager;
    private final Scheduler scheduler;
    private final PluginRuntime runtime;
    private final List<Subscription> subscriptions =
            new java.util.concurrent.CopyOnWriteArrayList<>();
    private boolean loadEventFired;

    /**
     * @param bridge the game contract
     * @param pluginLayer the loader that is the parent of every plugin loader: it must see the
     *     Paper API, this module and the runtime
     * @param pluginsDirectory directory scanned for plugin jars
     * @param logger log sink for the runtime
     */
    public PaperBinding(
            GameBridge bridge,
            ClassLoader pluginLayer,
            Path pluginsDirectory,
            System.Logger logger) {
        this(bridge, pluginLayer, pluginsDirectory, logger, null);
    }

    /**
     * @param nms the CraftBukkit facade and the live server handle, or null when no plugin holds
     *     the NMS grant (the facade is then never loaded: zero cost)
     */
    public PaperBinding(
            GameBridge bridge,
            ClassLoader pluginLayer,
            Path pluginsDirectory,
            System.Logger logger,
            NmsAccess nms) {
        this.pluginsDirectory = pluginsDirectory;
        this.server = nms == null ? new ErisServer(bridge) : facadeServer(bridge, nms);
        JulBridge.install(server.getLogger(), logger);
        EventBus bus = new EventBus(event -> event instanceof Cancellable c && c.isCancelled());
        this.manager = new ErisPluginManager(server, bus);
        // Subscribed before the scheduler subscribes itself, so that on the first tick
        // ServerLoadEvent fires before any task a plugin scheduled while enabling (Paper fires it
        // before the first tick as well, but earlier: right after the worlds are loaded).
        subscriptions.add(bridge.ticks().subscribe(this::onTick));
        this.scheduler = new Scheduler(bridge.ticks(), ASYNC_THREADS, ASYNC_QUEUE, logger);
        this.runtime =
                new PluginRuntime(
                        new PaperPluginHost(server, logger),
                        pluginLayer,
                        bus,
                        scheduler,
                        bridge.ticks()::isMainThread,
                        logger);
        manager.attach(runtime);
        server.install(manager, new ErisScheduler(scheduler, manager::boundaryOf));
    }

    private static ErisServer facadeServer(GameBridge bridge, NmsAccess nms) {
        CraftFacade facade =
                ServiceLoader.load(CraftFacade.class, nms.facade())
                        .findFirst()
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "The CraftBukkit facade jar has no CraftFacade"
                                                + " service"));
        return facade.newServer(bridge, nms.serverHandle());
    }

    /** Publishes the server, subscribes the hooks, then loads and enables every plugin. */
    public void start() throws IOException {
        if (Bukkit.getServer() != null) {
            throw new IllegalStateException("Bukkit.getServer() is already set in this JVM");
        }
        Files.createDirectories(pluginsDirectory);
        Bukkit.setServer(server);
        subscribeHooks();
        runtime.loadAll(pluginsDirectory);
        runtime.enableAll();
    }

    /** Disables every plugin, drops the hooks and stops the schedulers. */
    @Override
    public void close() {
        runtime.disableAll();
        subscriptions.forEach(Subscription::close);
        subscriptions.clear();
        scheduler.close();
    }

    /** The plugin runtime, for diagnostics and {@code /eris plugins}. */
    public PluginRuntime runtime() {
        return runtime;
    }

    private void subscribeHooks() {
        var hooks = server.bridge().hooks();
        subscriptions.add(hooks.join().subscribe(this::onJoin));
        subscriptions.add(hooks.quit().subscribe(this::onQuit));
        subscriptions.add(hooks.chat().subscribe(this::onChat));
        // The M2 hooks are subscribed when a plugin first listens for one of their events: until
        // then the game sees no subscriber and builds no payload (zero cost, ADR-008).
        var worldHooks = server.bridge().worldHooks();
        var entityHooks = server.bridge().entityHooks();
        lazy(
                () -> hooks.changedWorld().subscribe(this::onChangedWorld),
                PlayerChangedWorldEvent.class);
        lazy(() -> hooks.respawn().subscribe(this::onRespawn), PlayerRespawnEvent.class);
        lazy(() -> worldHooks.load().subscribe(this::onWorldLoad), WorldLoadEvent.class);
        // Always subscribed: the wrapper of an unloaded world must be dropped even with no
        // listener.
        subscriptions.add(worldHooks.unload().subscribe(this::onWorldUnload));
        lazy(
                () -> entityHooks.spawn().subscribe(this::onEntitySpawn),
                EntitySpawnEvent.class,
                CreatureSpawnEvent.class);
        lazy(
                () -> entityHooks.death().subscribe(this::onEntityDeath),
                EntityDeathEvent.class,
                PlayerDeathEvent.class);
        lazy(
                () -> entityHooks.teleport().subscribe(this::onEntityTeleport),
                EntityTeleportEvent.class,
                PlayerTeleportEvent.class);
        manager.onRegistration(this::listenerRegistered);
    }

    private final Map<Class<?>, Supplier<Subscription>> lazyHooks = new HashMap<>();
    private final Set<Supplier<Subscription>> subscribedHooks = new HashSet<>();

    private void lazy(Supplier<Subscription> subscribe, Class<?>... events) {
        for (Class<?> event : events) {
            lazyHooks.put(event, subscribe);
        }
    }

    private void listenerRegistered(Class<?> registration) {
        Supplier<Subscription> hook = lazyHooks.get(registration);
        if (hook == null) {
            return;
        }
        synchronized (this) {
            if (subscribedHooks.add(hook)) {
                subscriptions.add(hook.get());
            }
        }
    }

    // --- M2 hooks. Each checks for listeners before it builds anything, so a server whose plugins
    // do not listen allocates nothing here. -----------------------------------------------------

    private void onWorldLoad(WorldLoad load) {
        if (manager.hasListeners(WorldLoadEvent.class)) {
            manager.callEvent(new WorldLoadEvent(server.objects().world(load.world())));
        }
    }

    /** WorldUnloadEvent is cancellable in Bukkit; the game's unload cannot be refused. */
    private void onWorldUnload(WorldUnload unload) {
        try {
            if (manager.hasListeners(WorldUnloadEvent.class)) {
                manager.callEvent(new WorldUnloadEvent(server.objects().world(unload.world())));
            }
        } finally {
            server.objects().forgetWorld(unload.world().key());
        }
    }

    private void onChangedWorld(PlayerChangedWorld changed) {
        if (!manager.hasListeners(PlayerChangedWorldEvent.class)) {
            return;
        }
        World from = server.objects().worldByKey(changed.fromWorldKey());
        if (from != null) {
            manager.callEvent(
                    new PlayerChangedWorldEvent(server.objects().player(changed.player()), from));
        }
    }

    private void onRespawn(PlayerRespawn respawn) {
        if (!manager.hasListeners(PlayerRespawnEvent.class)) {
            return;
        }
        Location target = server.objects().location(respawn.location());
        PlayerRespawnEvent event =
                new PlayerRespawnEvent(
                        server.objects().player(respawn.player()),
                        target,
                        respawn.bedSpawn(),
                        respawn.anchorSpawn(),
                        PlayerRespawnEvent.RespawnReason.valueOf(respawn.cause().name()),
                        com.google.common.collect.ImmutableSet.builder());
        manager.callEvent(event);
        Location chosen = event.getRespawnLocation();
        if (!chosen.equals(target)) {
            respawn.location(server.objects().record(chosen));
        }
    }

    /**
     * Paper picks the event class by entity kind; the bridge does not carry the spawn reason, so a
     * living entity gets {@code CreatureSpawnEvent} with {@code DEFAULT} and every other entity
     * {@code EntitySpawnEvent} (known difference: no {@code ItemSpawnEvent}, no reasons).
     */
    private void onEntitySpawn(EntitySpawn spawn) {
        if (spawn.loadedFromDisk() || spawn.entity() instanceof PlayerBridge) {
            return;
        }
        boolean living = spawn.entity() instanceof LivingEntityBridge;
        if (!manager.hasListeners(living ? CreatureSpawnEvent.class : EntitySpawnEvent.class)) {
            return;
        }
        Entity entity = server.objects().entity(spawn.entity());
        EntitySpawnEvent event =
                living
                        ? new CreatureSpawnEvent(
                                (LivingEntity) entity, CreatureSpawnEvent.SpawnReason.DEFAULT)
                        : new EntitySpawnEvent(entity);
        manager.callEvent(event);
        spawn.cancelled(event.isCancelled());
    }

    /**
     * The death hook is not cancellable (a mod's death already happened), so a plugin that cancels
     * the Bukkit event is not honoured (known difference). Drops and experience are empty until
     * M3/M4.
     */
    private void onEntityDeath(EntityDeath death) {
        boolean player = death.entity() instanceof PlayerBridge;
        if (!manager.hasListeners(player ? PlayerDeathEvent.class : EntityDeathEvent.class)) {
            return;
        }
        LivingEntity entity = (LivingEntity) server.objects().entity(death.entity());
        Entity killer = death.killer().map(server.objects()::entity).orElse(null);
        var source = new ErisDamageSource(death.damageTypeKey(), killer);
        List<org.bukkit.inventory.ItemStack> drops = new ArrayList<>();
        manager.callEvent(
                player
                        ? new PlayerDeathEvent((Player) entity, source, drops, 0, (Component) null)
                        : new EntityDeathEvent(entity, source, drops));
    }

    /**
     * Game-originated teleports: players get {@code PlayerTeleportEvent}, others the entity one.
     */
    private void onEntityTeleport(EntityTeleport teleport) {
        boolean player = teleport.entity() instanceof PlayerBridge;
        if (!manager.hasListeners(player ? PlayerTeleportEvent.class : EntityTeleportEvent.class)) {
            return;
        }
        Entity entity = server.objects().entity(teleport.entity());
        Location from = server.objects().location(teleport.from());
        Location to = server.objects().location(teleport.to());
        Location result;
        boolean cancelled;
        if (player) {
            PlayerTeleportEvent event =
                    new PlayerTeleportEvent(
                            (Player) entity, from, to, ErisEntity.cause(teleport.reason()));
            manager.callEvent(event);
            cancelled = event.isCancelled();
            result = event.getTo();
        } else {
            EntityTeleportEvent event = new EntityTeleportEvent(entity, from, to);
            manager.callEvent(event);
            cancelled = event.isCancelled();
            result = event.getTo();
        }
        if (cancelled || result == null) {
            teleport.cancelled(true);
        } else if (!result.equals(to)) {
            teleport.to(server.objects().record(result));
        }
    }

    private void onTick() {
        server.mainQueue().drain();
        if (!loadEventFired) {
            loadEventFired = true;
            if (manager.hasListeners(ServerLoadEvent.class)) {
                manager.callEvent(new ServerLoadEvent(ServerLoadEvent.LoadType.STARTUP));
            }
        }
    }

    private void onJoin(PlayerJoin join) {
        // Always wrapped: attachments and metadata live on the wrapper from the first moment.
        Player player = server.objects().player(join.player());
        if (!manager.hasListeners(PlayerJoinEvent.class)) {
            return;
        }
        Component message =
                Component.translatable(
                                "multiplayer.player.joined", Component.text(player.getName()))
                        .color(NamedTextColor.YELLOW);
        manager.callEvent(new PlayerJoinEvent(player, message));
    }

    private void onQuit(PlayerQuit quit) {
        try {
            if (manager.hasListeners(PlayerQuitEvent.class)) {
                Player player = server.objects().player(quit.player());
                Component message =
                        Component.translatable(
                                        "multiplayer.player.left", Component.text(player.getName()))
                                .color(NamedTextColor.YELLOW);
                manager.callEvent(
                        new PlayerQuitEvent(
                                player, message, PlayerQuitEvent.QuitReason.DISCONNECTED));
            }
        } finally {
            server.objects().forget(quit.player().uuid());
        }
    }

    @SuppressWarnings("deprecation") // the legacy chat event is the one implemented in F4a
    private void onChat(PlayerChat chat) {
        if (!manager.hasListeners(AsyncPlayerChatEvent.class)) {
            return;
        }
        Set<Player> recipients = new HashSet<>();
        for (var online : server.bridge().onlinePlayers()) {
            recipients.add(server.objects().player(online));
        }
        AsyncPlayerChatEvent event =
                new AsyncPlayerChatEvent(
                        false, server.objects().player(chat.player()), chat.message(), recipients);
        manager.callEvent(event);
        chat.message(event.getMessage());
        chat.cancelled(event.isCancelled());
    }
}
