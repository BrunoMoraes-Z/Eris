// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldDirectory;
import dev.brms.eris.bridge.WorldUnload;
import dev.brms.eris.mc1211.platform.world.RuntimeLevel;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.LevelEvent;

/**
 * The loaded worlds, a copy-on-write snapshot kept from {@code LevelEvent.Load} and {@code Unload}
 * (not cancellable). The bridge is built at {@code ServerAboutToStart}, before the levels exist, so
 * the vanilla worlds arrive through the Load event like any other; levels already loaded when the
 * bridge is built are replayed silently. Naming, environment and UID rules are in {@link
 * WorldNames}. A world a plugin created (ADR-068) keeps the plugin's name and its own folder, and
 * is forgotten when it unloads.
 */
final class McWorlds implements WorldDirectory {

    private record Snapshot(
            List<WorldBridge> list,
            Map<String, WorldBridge> byKey,
            Map<String, WorldBridge> byName,
            Map<UUID, WorldBridge> byUuid) {}

    private static final Snapshot EMPTY = new Snapshot(List.of(), Map.of(), Map.of(), Map.of());

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final ErisWorldHooks hooks;
    private final WorldNames names;
    private final Path levelDir;
    private final Map<String, McWorld> all = new ConcurrentHashMap<>();
    private final Object lock = new Object();
    private volatile Snapshot snapshot = EMPTY;
    private final java.util.function.Consumer<LevelEvent.Load> loadListener = this::onLoad;
    private final java.util.function.Consumer<LevelEvent.Unload> unloadListener = this::onUnload;
    private final java.util.function.Consumer<ChunkEvent.Load> chunkLoadListener =
            this::onChunkLoad;
    private final java.util.function.Consumer<ChunkEvent.Unload> chunkUnloadingListener =
            event -> onChunkUnload(event, McWorld::chunkUnloading);
    private final java.util.function.Consumer<ChunkEvent.Unload> chunkUnloadListener =
            event -> onChunkUnload(event, McWorld::chunkUnloaded);

    McWorlds(ErisGameBridge bridge, ErisWorldHooks hooks) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.hooks = hooks;
        this.levelDir = server.getWorldPath(LevelResource.ROOT).toAbsolutePath().normalize();
        Path fileName = levelDir.getFileName();
        String base = fileName == null ? "world" : fileName.toString();
        this.names = new WorldNames(base, levelDir.resolve("eris-world-names.tsv"));
        NeoForge.EVENT_BUS.addListener(loadListener);
        NeoForge.EVENT_BUS.addListener(unloadListener);
        NeoForge.EVENT_BUS.addListener(chunkLoadListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, chunkUnloadingListener);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, chunkUnloadListener);
        for (ServerLevel level : server.getAllLevels()) {
            attach(level);
        }
    }

    void close() {
        NeoForge.EVENT_BUS.unregister(loadListener);
        NeoForge.EVENT_BUS.unregister(unloadListener);
        NeoForge.EVENT_BUS.unregister(chunkLoadListener);
        NeoForge.EVENT_BUS.unregister(chunkUnloadingListener);
        NeoForge.EVENT_BUS.unregister(chunkUnloadListener);
        all.values().forEach(McWorld::dropPluginTickets);
        synchronized (lock) {
            snapshot = EMPTY;
        }
        all.clear();
    }

    Optional<McWorld> find(String key) {
        McWorld world = all.get(key);
        return world != null && world.isLoaded() ? Optional.of(world) : Optional.empty();
    }

    McWorld forLevel(ServerLevel level) {
        return all.get(level.dimension().location().toString());
    }

    Iterable<McWorld> loadedWorlds() {
        List<McWorld> result = new ArrayList<>();
        for (WorldBridge world : snapshot.list()) {
            result.add((McWorld) world);
        }
        return result;
    }

    private McWorld attach(ServerLevel level) {
        String key = level.dimension().location().toString();
        McWorld world;
        synchronized (lock) {
            world = all.get(key);
            if (world == null) {
                RuntimeLevel made = level instanceof RuntimeLevel created ? created : null;
                Path dir =
                        made != null
                                ? made.folder()
                                : McWorldWrites.folderOf(level.dimension(), levelDir);
                String effects = level.dimensionType().effectsLocation().toString();
                world =
                        new McWorld(
                                bridge,
                                level,
                                made != null ? made.worldName() : names.nameFor(key),
                                WorldNames.readOrCreateUid(dir, true),
                                WorldNames.environment(effects),
                                dir);
                all.put(key, world);
            } else {
                world.attach(level);
            }
            publish(world);
        }
        return world;
    }

    /** Attaches a level that is being created, before any mod is told of it. */
    McWorld attachCreated(ServerLevel level) {
        return attach(level);
    }

    /** Drops a world for good: the next one of its key may be another folder, seed and UUID. */
    void forget(McWorld world) {
        bridge.chunkLoads().drain(world.key());
        synchronized (lock) {
            if (all.remove(world.key(), world)) {
                List<WorldBridge> list = new ArrayList<>(snapshot.list());
                list.remove(world);
                install(list);
            }
        }
        world.detach();
    }

    private void publish(McWorld added) {
        List<WorldBridge> list = new ArrayList<>(snapshot.list());
        list.remove(added);
        // After the last world of the same or a lower rank: a stable insertion keeps load order.
        int at = list.size();
        while (at > 0 && WorldNames.rank(list.get(at - 1).key()) > WorldNames.rank(added.key())) {
            at--;
        }
        list.add(at, added);
        install(list);
    }

    private void install(List<WorldBridge> list) {
        Map<String, WorldBridge> byKey = new HashMap<>();
        Map<String, WorldBridge> byName = new HashMap<>();
        Map<UUID, WorldBridge> byUuid = new HashMap<>();
        for (WorldBridge world : list) {
            byKey.put(world.key(), world);
            byName.put(world.name().toLowerCase(Locale.ROOT), world);
            byUuid.put(world.uuid(), world);
        }
        snapshot = new Snapshot(List.copyOf(list), byKey, byName, byUuid);
    }

    private void onLoad(LevelEvent.Load event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!server.isSameThread()) {
            // Notification only: re-post to the server thread (ADR-009 decision 7).
            server.execute(() -> onLoad(event));
            return;
        }
        McWorld world = attach(level);
        refreshPlayers();
        // A world being created has its events fired by its creator, with the spawn between them.
        if (!(level instanceof RuntimeLevel made && made.creating())) {
            hooks.fireInit(world);
            hooks.fireLoad(world);
        }
    }

    private void onUnload(LevelEvent.Unload event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (!server.isSameThread()) {
            server.execute(() -> onUnload(event));
            return;
        }
        McWorld world = forLevel(level);
        if (world == null) {
            return;
        }
        RuntimeLevel made = level instanceof RuntimeLevel created ? created : null;
        try {
            // Plugins never heard of the load of a world whose creation failed.
            if (hooks.unload().hasSubscribers() && !(made != null && made.creating())) {
                hooks.fireUnload(new WorldUnload(world));
            }
        } finally {
            if (made != null) {
                forget(world);
            } else {
                bridge.chunkLoads().drain(world.key());
                synchronized (lock) {
                    List<WorldBridge> list = new ArrayList<>(snapshot.list());
                    list.remove(world);
                    install(list);
                }
                world.detach();
            }
        }
    }

    private void onChunkLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level
                && event.getChunk() instanceof LevelChunk) {
            McWorld world = forLevel(level);
            if (world != null) {
                world.chunkLoaded((LevelChunk) event.getChunk());
            }
        }
    }

    private void onChunkUnload(
            ChunkEvent.Unload event, java.util.function.BiConsumer<McWorld, LevelChunk> step) {
        if (event.getLevel() instanceof ServerLevel level
                && event.getChunk() instanceof LevelChunk) {
            McWorld world = forLevel(level);
            if (world != null) {
                step.accept(world, (LevelChunk) event.getChunk());
            }
        }
    }

    /** Rebuilds the off-thread player lists of every world; call on join, quit, move, respawn. */
    void refreshPlayers() {
        refreshPlayers(null);
    }

    void refreshPlayers(ServerPlayer excluded) {
        if (!server.isSameThread()) {
            return;
        }
        Map<String, List<PlayerBridge>> byWorld = new HashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player != excluded) {
                byWorld.computeIfAbsent(
                                player.serverLevel().dimension().location().toString(),
                                k -> new ArrayList<>())
                        .add(bridge.wrap(player));
            }
        }
        for (McWorld world : all.values()) {
            world.setPlayers(List.copyOf(byWorld.getOrDefault(world.key(), List.of())));
        }
    }

    @Override
    public List<WorldBridge> list() {
        return snapshot.list();
    }

    @Override
    public Optional<WorldBridge> byKey(String key) {
        return Optional.ofNullable(snapshot.byKey().get(key));
    }

    @Override
    public Optional<WorldBridge> byName(String name) {
        return Optional.ofNullable(snapshot.byName().get(name.toLowerCase(Locale.ROOT)));
    }

    @Override
    public Optional<WorldBridge> byUuid(UUID uuid) {
        return Optional.ofNullable(snapshot.byUuid().get(uuid));
    }

    @Override
    public WorldBridge defaultWorld() {
        Snapshot current = snapshot;
        WorldBridge overworld = current.byKey().get(WorldNames.OVERWORLD);
        if (overworld != null) {
            return overworld;
        }
        if (current.list().isEmpty()) {
            throw new IllegalStateException("No world is loaded yet");
        }
        return current.list().get(0);
    }
}
