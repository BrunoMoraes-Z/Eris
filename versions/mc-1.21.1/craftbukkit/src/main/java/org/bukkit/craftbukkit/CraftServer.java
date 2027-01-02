// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.mc1211.paper.CraftFacade;
import dev.brms.eris.mc1211.paper.ErisServer;
import java.util.AbstractMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.Util;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;
import org.bukkit.World;
import org.bukkit.command.SimpleCommandMap;

/**
 * The {@code Server} of a server with the CraftBukkit facade (ADR-012). Plugins cast {@code
 * Bukkit.getServer()} to this class and call {@link #getServer()} or {@link #getHandle()}; the
 * signatures are those of Paper 1.21.1 ({@code javap} of {@code CraftServer} in the Paper
 * 1.21.1-133 server jar: {@code DedicatedServer getServer()}, {@code DedicatedPlayerList
 * getHandle()}).
 *
 * <p>Everything else is the Eris implementation it extends. Paper declares the class {@code final};
 * so does this one.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public final class CraftServer extends ErisServer {

    private final MinecraftServer console;

    /**
     * Paper's field of this name, for plugins that read it off {@code getServer().getClass()} to
     * register commands (ADR-012). It holds the server's one live command map. Paper declares it as
     * {@code CraftCommandMap}, a class Eris does not have, so it is typed as the API superclass.
     * Like the fields below it is for reading: a plugin's write to it is ignored.
     */
    private final SimpleCommandMap commandMap;

    // The other fields of the plain server that carry Paper's names, so that turning the facade on
    // takes no reflective lookup away. The last two are set once they exist. A plugin's write to
    // one is ignored.
    private final String bukkitVersion;
    private final java.util.logging.Logger logger;
    private final org.bukkit.help.HelpMap helpMap;
    private final org.bukkit.plugin.messaging.Messenger messenger;

    @SuppressWarnings("removal") // Paper's type, deprecated for removal
    private volatile org.bukkit.plugin.SimplePluginManager pluginManager;

    private volatile org.bukkit.scheduler.BukkitScheduler scheduler;

    /**
     * Paper's {@code private final Map<String, World> worlds}, keyed by the lower-cased world name.
     * WorldEdit's and FastAsyncWorldEdit's adapters reach it with {@code
     * getDeclaredField("worlds")} and {@code setAccessible}: they read it and, to regenerate a
     * region, put a temporary world in and take it out again. Here it is a live view of the
     * server's worlds plus the entries a plugin put in itself.
     */
    private final Map<String, World> worlds =
            new LiveWorldMap(this::isPrimaryThread, this::getWorlds);

    /**
     * @param console the live server (a {@code DedicatedServer} on a dedicated server)
     */
    public CraftServer(GameBridge bridge, CraftFacade facade, MinecraftServer console) {
        super(bridge, facade);
        this.console = console;
        this.commandMap = super.getCommandMap();
        this.bukkitVersion = super.getBukkitVersion();
        this.logger = super.getLogger();
        this.helpMap = super.getHelpMap();
        this.messenger = super.getMessenger();
    }

    @SuppressWarnings("removal")
    @Override
    protected void installed() {
        pluginManager = (org.bukkit.plugin.SimplePluginManager) getPluginManager();
        scheduler = getScheduler();
    }

    /**
     * The player list, as Paper returns it.
     *
     * @throws ClassCastException on a server that is not dedicated (never a plugin host)
     */
    public DedicatedPlayerList getHandle() {
        return (DedicatedPlayerList) console.getPlayerList();
    }

    /**
     * Paper's {@code public SimpleCommandMap getCommandMap()}, declared on this class: the Cloud
     * command framework (SkinsRestorer, many others) reads it with {@code getDeclaredMethod}, which
     * does not find a method that only a superclass declares.
     */
    @Override
    public SimpleCommandMap getCommandMap() {
        return super.getCommandMap();
    }

    /**
     * The Minecraft server, as Paper returns it.
     *
     * @throws ClassCastException on a server that is not dedicated (never a plugin host)
     */
    public DedicatedServer getServer() {
        return (DedicatedServer) console;
    }

    /**
     * The effect of {@code org.spigotmc.WatchdogThread.tick()} (ADR-059): the next tick time the
     * vanilla watchdog measures from moves to now, never backwards. Server thread only: the field
     * is the tick loop's own, and a call from elsewhere does nothing.
     */
    public void erisTickWatchdog() {
        if (console.isSameThread()) {
            console.nextTickTimeNanos = Math.max(console.nextTickTimeNanos, Util.getNanos());
        }
    }

    /**
     * The live {@code worlds} map. Reads see the server's loaded worlds, then the entries put by
     * plugins, which win on the same key as in Paper's {@code HashMap}.
     *
     * <p>Decisions:
     *
     * <ul>
     *   <li>Lookups ({@code get}, {@code containsKey}) check the plugin entries (a concurrent map)
     *       and then the snapshot of the loaded worlds, without copying a map per call. On the main
     *       thread the snapshot is rebuilt first: the world count is tiny (the three dimensions
     *       plus a few), and the game offers no cheaper "did the list change" signal. Iteration,
     *       {@code size} and {@code values} merge both on demand.
     *   <li>{@code put} and {@code remove} touch only the plugin entries. {@code remove} of a real
     *       loaded world answers that world, as Paper's {@code HashMap} would, but does not hide
     *       it: a world is loaded or unloaded through the game, and hiding a live world from
     *       plugins that read only this map while the rest of the server still resolves it would be
     *       inconsistent and unsafe.
     *   <li>Other threads read the last snapshot the main thread took; they cannot ask the game.
     *       Before the first main-thread read the snapshot is empty (worlds do not exist yet when
     *       the server object is built), so such a read sees only the plugin entries.
     * </ul>
     */
    static final class LiveWorldMap extends AbstractMap<String, World> {

        private final java.util.function.BooleanSupplier primaryThread;
        private final java.util.function.Supplier<? extends java.util.List<World>> loaded;
        private final Map<String, World> added = new ConcurrentHashMap<>();
        private volatile Map<String, World> snapshot = Map.of();

        LiveWorldMap(
                java.util.function.BooleanSupplier primaryThread,
                java.util.function.Supplier<? extends java.util.List<World>> loaded) {
            this.primaryThread = primaryThread;
            this.loaded = loaded;
        }

        private Map<String, World> loadedWorlds() {
            if (primaryThread.getAsBoolean()) {
                Map<String, World> live = new LinkedHashMap<>();
                for (World world : loaded.get()) {
                    live.put(world.getName().toLowerCase(Locale.ROOT), world);
                }
                snapshot = live;
                return live;
            }
            return snapshot;
        }

        private Map<String, World> merged() {
            Map<String, World> all = new LinkedHashMap<>(loadedWorlds());
            all.putAll(added);
            return all;
        }

        @Override
        public Set<Entry<String, World>> entrySet() {
            return java.util.Collections.unmodifiableSet(merged().entrySet());
        }

        @Override
        public World get(Object key) {
            if (!(key instanceof String name)) {
                return null;
            }
            World own = added.get(name);
            return own != null ? own : loadedWorlds().get(name);
        }

        @Override
        public boolean containsKey(Object key) {
            return get(key) != null;
        }

        @Override
        public World put(String key, World world) {
            World previous = get(key);
            added.put(key, world);
            return previous;
        }

        @Override
        public World remove(Object key) {
            if (!(key instanceof String name)) {
                return null;
            }
            World previous = get(name);
            added.remove(name);
            return previous;
        }

        @Override
        public int size() {
            return merged().size();
        }
    }
}
