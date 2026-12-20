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
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;
import org.bukkit.World;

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
     * The Minecraft server, as Paper returns it.
     *
     * @throws ClassCastException on a server that is not dedicated (never a plugin host)
     */
    public DedicatedServer getServer() {
        return (DedicatedServer) console;
    }

    /**
     * The live {@code worlds} map. Reads see the server's loaded worlds (a snapshot kept for other
     * threads, which cannot ask the game), then the entries put by plugins, which win on the same
     * key as in Paper's {@code HashMap}. Puts and removes touch only the plugin entries: a world is
     * loaded or unloaded through the game, never through this map.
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

        private Map<String, World> merged() {
            if (primaryThread.getAsBoolean()) {
                Map<String, World> live = new LinkedHashMap<>();
                for (World world : loaded.get()) {
                    live.put(world.getName().toLowerCase(Locale.ROOT), world);
                }
                snapshot = live;
            }
            Map<String, World> all = new LinkedHashMap<>(snapshot);
            all.putAll(added);
            return all;
        }

        @Override
        public Set<Entry<String, World>> entrySet() {
            return java.util.Collections.unmodifiableSet(merged().entrySet());
        }

        @Override
        public World get(Object key) {
            return key instanceof String name ? merged().get(name) : null;
        }

        @Override
        public boolean containsKey(Object key) {
            return key instanceof String name && merged().containsKey(name);
        }

        @Override
        public World put(String key, World world) {
            World previous = merged().get(key);
            added.put(key, world);
            return previous;
        }

        @Override
        public World remove(Object key) {
            if (!(key instanceof String name)) {
                return null;
            }
            World previous = merged().get(name);
            added.remove(name);
            return previous;
        }

        @Override
        public int size() {
            return merged().size();
        }
    }
}
