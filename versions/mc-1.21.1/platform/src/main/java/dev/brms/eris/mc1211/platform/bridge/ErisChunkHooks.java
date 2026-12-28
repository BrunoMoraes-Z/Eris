// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ChunkEntities;
import dev.brms.eris.bridge.ChunkHooks;
import dev.brms.eris.bridge.ChunkLoaded;
import dev.brms.eris.bridge.ChunkUnloading;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.HookPoint;
import dev.brms.eris.bridge.PlayerChunk;
import dev.brms.eris.bridge.SimpleHookPoint;
import dev.brms.eris.mc1211.platform.ChunkMixinSupport;
import dev.brms.eris.mc1211.platform.EntityChunkView;
import dev.brms.eris.mc1211.platform.mixin.ServerLevelEntityManagerAccess;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkHolder;
import net.minecraft.server.level.FullChunkStatus;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.entity.PersistentEntitySectionManager;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.level.ChunkEvent;
import net.neoforged.neoforge.event.level.ChunkWatchEvent;
import net.neoforged.neoforge.event.tick.LevelTickEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * The chunk hooks (ADR-070 track K). All on the server thread; every NeoForge listener is
 * registered only while a plugin listens.
 *
 * <p>Plugins are never called from inside {@code ChunkEvent.Load}: NeoForge documents deadlocks for
 * a listener that touches the world there. The event only notes the chunk, and the load is
 * delivered at the end of the level's tick or at the start of the next server tick, so up to one
 * tick late. A chunk that is gone by then is dropped and its unload stays silent. A chunk that is
 * not full by then waits: the game posts no second {@code Load} for it. The unload is asked from
 * the chunk map itself, not from {@code ChunkEvent.Unload}, where a reload would read the old file.
 */
final class ErisChunkHooks implements ChunkHooks, ChunkMixinSupport.Handler {

    /** A load that was noted and not yet delivered. */
    record Pending(LevelChunk chunk, boolean newChunk) {}

    /**
     * When the unload of a chunk was last asked about, and whether that was already a repeat within
     * {@link #UNLOAD_DELAY_TICKS}.
     */
    record Asked(int tick, boolean again) {}

    /**
     * Paper's default {@code delay-chunk-unloads-by}, 10 s. A handler that reads what it is being
     * asked about loads it again; without a delay the same chunk is asked every few ticks.
     */
    static final int UNLOAD_DELAY_TICKS = 200;

    private static final TicketType<ChunkPos> UNLOAD_DELAY =
            TicketType.create(
                    "eris_unload_delay",
                    Comparator.comparingLong(ChunkPos::toLong),
                    UNLOAD_DELAY_TICKS);

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final System.Logger logger;
    private final SimpleHookPoint<ChunkLoaded> load;
    private final SimpleHookPoint<ChunkUnloading> unload;
    private final SimpleHookPoint<ChunkEntities> entitiesLoad;
    private final SimpleHookPoint<ChunkEntities> entitiesUnload;
    private final SimpleHookPoint<PlayerChunk> playerChunk;
    private final HookPoint<ChunkLoaded> loadActive;
    private final HookPoint<ChunkUnloading> unloadActive;
    private final HookPoint<ChunkEntities> entitiesLoadActive;
    private final HookPoint<ChunkEntities> entitiesUnloadActive;
    private final HookPoint<PlayerChunk> playerChunkActive;
    private final Consumer<ChunkEvent.Load> loadListener = this::onLoad;
    private final Consumer<LevelTickEvent.Post> levelTickListener = this::onLevelTick;
    private final Consumer<ServerTickEvent.Pre> serverTickListener = this::onServerTick;
    private final Consumer<ChunkWatchEvent.Sent> sentListener = this::onSent;
    // Guarded by this.
    private boolean closed;
    private boolean noting;
    private boolean draining;
    private boolean sending;
    private boolean failed;

    ErisChunkHooks(ErisGameBridge bridge, System.Logger logger) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.logger = logger;
        this.load = new SimpleHookPoint<>("chunk.load", logger);
        this.unload = new SimpleHookPoint<>("chunk.unload", logger);
        this.entitiesLoad = new SimpleHookPoint<>("chunk.entitiesLoad", logger);
        this.entitiesUnload = new SimpleHookPoint<>("chunk.entitiesUnload", logger);
        this.playerChunk = new SimpleHookPoint<>("chunk.player", logger);
        this.loadActive = new ActivatingHookPoint<>(load, this::sync);
        this.unloadActive = new ActivatingHookPoint<>(unload, this::sync);
        this.entitiesLoadActive = new ActivatingHookPoint<>(entitiesLoad, this::sync);
        this.entitiesUnloadActive = new ActivatingHookPoint<>(entitiesUnload, this::sync);
        this.playerChunkActive = new ActivatingHookPoint<>(playerChunk, this::sync);
    }

    @Override
    public HookPoint<ChunkLoaded> load() {
        return loadActive;
    }

    @Override
    public HookPoint<ChunkUnloading> unload() {
        return unloadActive;
    }

    @Override
    public HookPoint<ChunkEntities> entitiesLoad() {
        return entitiesLoadActive;
    }

    @Override
    public HookPoint<ChunkEntities> entitiesUnload() {
        return entitiesUnloadActive;
    }

    @Override
    public HookPoint<PlayerChunk> playerChunk() {
        return playerChunkActive;
    }

    private synchronized void sync() {
        if (closed) {
            return;
        }
        // An unload listener needs the notes too: a chunk taken back is parked there until it
        // is full again, and its next unload stays silent.
        boolean wantsNotes = load.hasSubscribers() || unload.hasSubscribers();
        if (wantsNotes != noting) {
            noting = wantsNotes;
            if (wantsNotes) {
                NeoForge.EVENT_BUS.addListener(loadListener);
            } else {
                NeoForge.EVENT_BUS.unregister(loadListener);
            }
        }
        boolean wantsDrain = wantsNotes || entitiesLoad.hasSubscribers();
        if (wantsDrain != draining) {
            draining = wantsDrain;
            if (wantsDrain) {
                NeoForge.EVENT_BUS.addListener(levelTickListener);
                NeoForge.EVENT_BUS.addListener(serverTickListener);
            } else {
                NeoForge.EVENT_BUS.unregister(levelTickListener);
                NeoForge.EVENT_BUS.unregister(serverTickListener);
            }
        }
        // A plugin may subscribe off the server thread, which alone touches the notes.
        server.execute(this::forgetUnwanted);
        boolean wantsSent = playerChunk.hasSubscribers();
        if (wantsSent != sending) {
            sending = wantsSent;
            if (wantsSent) {
                NeoForge.EVENT_BUS.addListener(sentListener);
            } else {
                NeoForge.EVENT_BUS.unregister(sentListener);
            }
        }
        boolean mixins =
                wantsDrain
                        || wantsSent
                        || unload.hasSubscribers()
                        || entitiesUnload.hasSubscribers();
        if (mixins) {
            ChunkMixinSupport.set(this);
        } else {
            ChunkMixinSupport.clear(this);
        }
    }

    private void forgetUnwanted() {
        boolean loads = load.hasSubscribers() || unload.hasSubscribers();
        boolean entities = entitiesLoad.hasSubscribers();
        forEachWorld(world -> {
            if (!loads) {
                world.pendingLoads().clear();
                world.askedUnloads().clear();
            }
            if (!entities) {
                world.pendingEntities().clear();
            }
            if (!entitiesUnload.hasSubscribers()) {
                world.askedEntityUnloads().clear();
            }
        });
    }

    synchronized void close() {
        if (closed) {
            return;
        }
        closed = true;
        if (noting) {
            NeoForge.EVENT_BUS.unregister(loadListener);
        }
        if (draining) {
            NeoForge.EVENT_BUS.unregister(levelTickListener);
            NeoForge.EVENT_BUS.unregister(serverTickListener);
        }
        if (sending) {
            NeoForge.EVENT_BUS.unregister(sentListener);
        }
        ChunkMixinSupport.clear(this);
        forEachWorld(world -> {
            world.pendingLoads().clear();
            world.pendingEntities().clear();
        });
    }

    private void forEachWorld(Consumer<McWorld> action) {
        McWorlds worlds = bridge.mcWorlds();
        if (worlds != null) {
            worlds.loadedWorlds().forEach(action);
        }
    }

    private McWorld world(ServerLevel level) {
        return bridge.mcWorlds().forLevel(level);
    }

    private McChunk view(McWorld world, long pos) {
        return new McChunk(bridge, world, ChunkPos.getX(pos), ChunkPos.getZ(pos));
    }

    // --- Loads ------------------------------------------------------------------------------

    private void onLoad(ChunkEvent.Load event) {
        if (event.getLevel() instanceof ServerLevel level
                && event.getChunk() instanceof LevelChunk chunk
                && server.isSameThread()) {
            McWorld world = world(level);
            if (world != null) {
                long pos = chunk.getPos().toLong();
                world.pendingLoads().put(pos, new Pending(chunk, event.isNewChunk()));
                // Loaded again soon after it was asked about: stays for a while, as on Paper.
                if (recent(world.askedUnloads().get(pos))) {
                    hold(level, pos);
                }
            }
        }
    }

    private void onLevelTick(LevelTickEvent.Post event) {
        if (event.getLevel() instanceof ServerLevel level) {
            McWorld world = world(level);
            if (world != null) {
                drain(world, level);
            }
        }
    }

    private void onServerTick(ServerTickEvent.Pre event) {
        // A copy: a handler may create or unload a world.
        for (McWorld world : bridge.mcWorlds().loadedWorlds()) {
            ServerLevel level = world.levelOrNull();
            if (level != null) {
                drain(world, level);
            }
        }
    }

    /**
     * Delivers what was noted before this call. What a handler causes is noted for the next one, so
     * a handler that loads the neighbour cannot walk the world within one tick.
     */
    private void drain(McWorld world, ServerLevel level) {
        if (stopping()) {
            return;
        }
        try {
            var loads = world.pendingLoads();
            if (!loads.isEmpty()) {
                for (long pos : loads.keySet().toArray(new Long[0])) {
                    Pending pending = loads.get(pos);
                    if (pending == null) {
                        continue;
                    }
                    if (world.loadedChunk(pos) != pending.chunk()) {
                        loads.remove(pos);
                        continue;
                    }
                    if (!pending.chunk().getFullStatus().isOrAfter(FullChunkStatus.FULL)) {
                        continue;
                    }
                    loads.remove(pos);
                    if (load.hasSubscribers()) {
                        load.fire(new ChunkLoaded(view(world, pos), pending.newChunk()));
                    }
                }
            }
            var entities = world.pendingEntities();
            if (!entities.isEmpty()) {
                EntityChunkView manager = entityView(level);
                for (long pos : entities.toArray(new Long[0])) {
                    // After the load of its chunk.
                    if (loads.containsKey(pos) || !entities.remove(pos)) {
                        continue;
                    }
                    if (entitiesLoad.hasSubscribers() && manager.eris$entitiesLoaded(pos)) {
                        entitiesLoad.fire(
                                new ChunkEntities(view(world, pos), entities(manager, pos)));
                    }
                }
            }
        } catch (Throwable t) {
            failure(t);
        }
    }

    // --- Unload -----------------------------------------------------------------------------

    @Override
    public boolean unloading(ServerLevel level, long pos, ChunkHolder holder) {
        try {
            if (!unload.hasSubscribers() || stopping() || !server.isSameThread()) {
                return false;
            }
            McWorld world = world(level);
            ChunkAccess latest = holder.getLatestChunk();
            if (world == null
                    || !(latest instanceof LevelChunk chunk)
                    // Its load was never delivered: the plugins never heard of it.
                    || world.pendingLoads().containsKey(pos)) {
                return false;
            }
            Asked last = world.askedUnloads().get(pos);
            prune(world.askedUnloads(), asked -> !recent(asked));
            world.askedUnloads().put(pos, new Asked(server.getTickCount(), recent(last)));
            LevelChunk before = ChunkMixinSupport.offer(level, holder, chunk);
            world.chunkOffered(chunk);
            try {
                unload.fire(new ChunkUnloading(view(world, pos)));
            } finally {
                world.chunkWithdrawn(chunk);
                ChunkMixinSupport.withdraw(holder, before);
            }
            return true;
        } catch (Throwable t) {
            // The unload goes on: a chunk left in the pending unloads would never be saved.
            failure(t);
            return false;
        }
    }

    @Override
    public void unloadDone(
            ServerLevel level, long pos, ChunkHolder holder, boolean removed, boolean asked) {
        try {
            McWorld world = world(level);
            if (world == null) {
                return;
            }
            if (removed) {
                world.pendingLoads().remove(pos);
            } else if (asked && holder.getLatestChunk() instanceof LevelChunk chunk) {
                // Taken back: the game posts no second load, so the plugins hear it from here.
                world.pendingLoads().put(pos, new Pending(chunk, false));
                // Taken back for the second time in a short while: two chunks that read each
                // other would otherwise revive each other every few ticks.
                Asked last = world.askedUnloads().get(pos);
                if (last != null && last.again()) {
                    hold(level, pos);
                }
            }
        } catch (Throwable t) {
            failure(t);
        }
    }

    /** A crash stops the server without {@code ServerStoppingEvent}. */
    private boolean stopping() {
        return bridge.isStopping() || server.isStopped();
    }

    private boolean recent(Asked asked) {
        return asked != null && server.getTickCount() - asked.tick() < UNLOAD_DELAY_TICKS;
    }

    /** Keeps a map of past questions from growing with every chunk the server ever unloaded. */
    private static <V> void prune(Map<Long, V> asked, Predicate<V> expired) {
        if (asked.size() >= 4096) {
            asked.values().removeIf(expired);
        }
    }

    private static void hold(ServerLevel level, long pos) {
        ChunkPos chunk = new ChunkPos(pos);
        level.getChunkSource().addRegionTicket(UNLOAD_DELAY, chunk, 0, chunk);
    }

    // --- Entities ---------------------------------------------------------------------------

    @Override
    public boolean wantsEntityUnload() {
        return entitiesUnload.hasSubscribers() && !stopping() && server.isSameThread();
    }

    @Override
    public boolean entitiesHeld(PersistentEntitySectionManager<?> manager, long pos) {
        ServerLevel level = levelOf(manager);
        McWorld world = level == null ? null : world(level);
        if (world == null) {
            return false;
        }
        Integer last = world.askedEntityUnloads().get(pos);
        return last != null && server.getTickCount() - last < UNLOAD_DELAY_TICKS;
    }

    @Override
    public void entitiesUnloading(PersistentEntitySectionManager<?> manager, long pos) {
        try {
            ServerLevel level = levelOf(manager);
            McWorld world = level == null ? null : world(level);
            // A load that was never delivered is dropped, and this unload with it.
            if (world == null || world.pendingEntities().remove(pos)) {
                return;
            }
            int now = server.getTickCount();
            prune(world.askedEntityUnloads(), tick -> now - tick >= UNLOAD_DELAY_TICKS);
            world.askedEntityUnloads().put(pos, now);
            entitiesUnload.fire(
                    new ChunkEntities(view(world, pos), entities((EntityChunkView) manager, pos)));
        } catch (Throwable t) {
            failure(t);
        }
    }

    @Override
    public void entitiesKept(PersistentEntitySectionManager<?> manager, long pos) {
        entitiesLoaded(manager, pos);
    }

    @Override
    public void entitiesLoaded(PersistentEntitySectionManager<?> manager, long pos) {
        try {
            if (!entitiesLoad.hasSubscribers() || !server.isSameThread()) {
                return;
            }
            ServerLevel level = levelOf(manager);
            McWorld world = level == null ? null : world(level);
            if (world != null) {
                world.pendingEntities().add(pos);
            }
        } catch (Throwable t) {
            failure(t);
        }
    }

    private static EntityChunkView entityView(ServerLevel level) {
        return (EntityChunkView) ((ServerLevelEntityManagerAccess) level).eris$entityManager();
    }

    private ServerLevel levelOf(PersistentEntitySectionManager<?> manager) {
        for (ServerLevel level : server.getAllLevels()) {
            if (((ServerLevelEntityManagerAccess) level).eris$entityManager() == manager) {
                return level;
            }
        }
        return null;
    }

    private List<EntityBridge> entities(EntityChunkView manager, long pos) {
        List<Entity> found = manager.eris$entitiesOfChunk(pos);
        List<EntityBridge> result = new ArrayList<>(found.size());
        for (Entity entity : found) {
            result.add(bridge.entity(entity));
        }
        return result;
    }

    // --- Chunks of a player ------------------------------------------------------------------

    private void onSent(ChunkWatchEvent.Sent event) {
        playerChunk(event.getPlayer(), event.getPos(), true);
    }

    @Override
    public void chunkDropped(ServerPlayer player, ChunkPos pos) {
        playerChunk(player, pos, false);
    }

    private void playerChunk(ServerPlayer player, ChunkPos pos, boolean sent) {
        try {
            if (!playerChunk.hasSubscribers()
                    || player instanceof FakePlayer
                    || !server.isSameThread()) {
                return;
            }
            McWorld world = world(player.serverLevel());
            if (world != null) {
                playerChunk.fire(
                        new PlayerChunk(bridge.wrap(player), view(world, pos.toLong()), sent));
            }
        } catch (Throwable t) {
            failure(t);
        }
    }

    private void failure(Throwable t) {
        if (!failed) {
            failed = true;
            logger.log(
                    System.Logger.Level.WARNING,
                    "Eris chunk hook failed and was skipped (the game goes on): " + t);
        }
    }
}
