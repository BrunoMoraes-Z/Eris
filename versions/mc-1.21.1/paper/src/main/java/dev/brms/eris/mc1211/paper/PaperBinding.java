// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.PlayerChat;
import dev.brms.eris.bridge.PlayerJoin;
import dev.brms.eris.bridge.PlayerQuit;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.plugin.NmsAccess;
import dev.brms.eris.plugin.PluginRuntime;
import dev.brms.eris.plugin.event.EventBus;
import dev.brms.eris.plugin.scheduler.Scheduler;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.ServiceLoader;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.Cancellable;
import org.bukkit.event.player.AsyncPlayerChatEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.ServerLoadEvent;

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
    private final List<Subscription> subscriptions = new ArrayList<>();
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
