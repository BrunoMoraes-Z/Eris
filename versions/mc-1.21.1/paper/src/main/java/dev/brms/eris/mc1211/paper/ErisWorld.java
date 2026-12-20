// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedWorld;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.Chunk;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.metadata.MetadataValue;
import org.bukkit.plugin.Plugin;

/**
 * A {@code World} backed by a {@link WorldBridge}: identity, environment, spawn, time, weather,
 * game rules, players, entities and chunks. Blocks, biomes, borders, sounds and the other members
 * of M3 and later throw a clear {@link UnsupportedOperationException}.
 *
 * <p>The thread rules are those of ADR-009 (see {@link AsyncGuard}). Known differences from Paper:
 * {@code setFullTime} fires no {@code TimeSkipEvent}; the world name of a modded dimension is
 * {@code namespace_path} (ADR-015).
 *
 * <p>Public and non-final only so the CraftBukkit facade (ADR-012) can extend it; the constructor
 * is protected and nothing here is meant for plugins.
 */
@SuppressWarnings({"unchecked", "this-escape"}) // erased stubs; subclasses are the facade
public class ErisWorld extends UnsupportedWorld {

    private final ErisServer server;
    private final WorldBridge bridge;

    protected ErisWorld(ErisServer server, WorldBridge bridge) {
        this.server = server;
        this.bridge = bridge;
    }

    /** The bridge world (facade use). */
    protected final WorldBridge bridge() {
        return bridge;
    }

    /** The server (facade use). */
    protected final ErisServer erisServer() {
        return server;
    }

    @Override
    public String getName() {
        return bridge.name();
    }

    @Override
    public UUID getUID() {
        return bridge.uuid();
    }

    @Override
    public NamespacedKey getKey() {
        NamespacedKey key = NamespacedKey.fromString(bridge.key());
        if (key == null) {
            throw new IllegalStateException("Not a namespaced key: " + bridge.key());
        }
        return key;
    }

    @Override
    public Environment getEnvironment() {
        return switch (bridge.environment()) {
            case NORMAL -> Environment.NORMAL;
            case NETHER -> Environment.NETHER;
            case THE_END -> Environment.THE_END;
            case CUSTOM -> Environment.CUSTOM;
        };
    }

    @Override
    public long getSeed() {
        return bridge.seed();
    }

    @Override
    public int getMinHeight() {
        return bridge.minHeight();
    }

    @Override
    public int getMaxHeight() {
        return bridge.maxHeight();
    }

    // --- Spawn, time, weather ---------------------------------------------------------------

    @Override
    public Location getSpawnLocation() {
        AsyncGuard.racy(server, "World#getSpawnLocation");
        return server.objects().location(bridge.spawn());
    }

    @Override
    public boolean setSpawnLocation(Location location) {
        if (location == null) {
            throw new IllegalArgumentException("location");
        }
        return setSpawnLocation(
                location.getBlockX(),
                location.getBlockY(),
                location.getBlockZ(),
                location.getYaw());
    }

    @Override
    public boolean setSpawnLocation(int x, int y, int z, float angle) {
        AsyncGuard.catchOp(server, AsyncGuard.WORLD_SPAWN);
        return bridge.setSpawn(new LocationRecord(bridge.key(), x, y, z, angle, 0));
    }

    @Override
    public boolean setSpawnLocation(int x, int y, int z) {
        return setSpawnLocation(x, y, z, 0.0f);
    }

    @Override
    public long getTime() {
        AsyncGuard.racy(server, "World#getTime");
        return bridge.dayTime();
    }

    @Override
    public void setTime(long time) {
        AsyncGuard.run(
                server, "World#setTime", () -> bridge.setDayTime(Math.floorMod(time, 24000L)));
    }

    /** Paper: the unbounded day time ({@code ServerLevel#getDayTime}), not the world age. */
    @Override
    public long getFullTime() {
        AsyncGuard.racy(server, "World#getFullTime");
        return bridge.dayTimeTotal();
    }

    /** Paper's {@code setFullTime} also fires {@code TimeSkipEvent}; Eris does not (yet). */
    @Override
    public void setFullTime(long time) {
        AsyncGuard.run(server, "World#setFullTime", () -> bridge.dayTimeTotal(time));
    }

    @Override
    public long getGameTime() {
        AsyncGuard.racy(server, "World#getGameTime");
        return bridge.fullTime();
    }

    @Override
    public boolean hasStorm() {
        return bridge.isRaining();
    }

    @Override
    public void setStorm(boolean hasStorm) {
        AsyncGuard.run(server, "World#setStorm", () -> bridge.setRaining(hasStorm));
    }

    @Override
    public boolean isThundering() {
        return bridge.isThundering();
    }

    @Override
    public void setThundering(boolean thundering) {
        AsyncGuard.run(server, "World#setThundering", () -> bridge.setThundering(thundering));
    }

    // --- Game rules -------------------------------------------------------------------------

    @Override
    public String getGameRuleValue(String rule) {
        return rule == null ? null : bridge.gameRule(rule).orElse(null);
    }

    @Override
    public boolean isGameRule(String rule) {
        return rule != null && bridge.gameRule(rule).isPresent();
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Object getGameRuleValue(GameRule rule) {
        if (rule == null) {
            throw new IllegalArgumentException("GameRule cannot be null");
        }
        String raw = bridge.gameRule(rule.getName()).orElse(null);
        if (raw == null) {
            return null;
        }
        Class<?> type = rule.getType();
        if (type == Boolean.class) {
            return Boolean.parseBoolean(raw);
        }
        if (type == Integer.class) {
            return Integer.parseInt(raw);
        }
        throw new IllegalArgumentException("Unsupported game rule type " + type.getName());
    }

    // --- Players and entities ---------------------------------------------------------------

    @Override
    public List<Player> getPlayers() {
        AsyncGuard.racy(server, "World#getPlayers");
        List<Player> players = new ArrayList<>();
        for (var player : bridge.players()) {
            players.add(server.objects().player(player));
        }
        return players;
    }

    @Override
    public List<Entity> getEntities() {
        AsyncGuard.racy(server, "World#getEntities");
        List<Entity> entities = new ArrayList<>();
        for (EntityBridge entity : bridge.entities()) {
            entities.add(server.objects().entity(entity));
        }
        return entities;
    }

    @Override
    public List<LivingEntity> getLivingEntities() {
        AsyncGuard.racy(server, "World#getLivingEntities");
        List<LivingEntity> entities = new ArrayList<>();
        for (EntityBridge entity : bridge.entities()) {
            if (entity instanceof LivingEntityBridge) {
                entities.add((LivingEntity) server.objects().entity(entity));
            }
        }
        return entities;
    }

    @Override
    public Entity getEntity(UUID uuid) {
        if (uuid == null) {
            throw new IllegalArgumentException("uuid cannot be null");
        }
        return bridge.entity(uuid).map(server.objects()::entity).orElse(null);
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Collection getEntitiesByClass(Class type) {
        List<Entity> matching = new ArrayList<>();
        for (Entity entity : getEntities()) {
            if (type.isInstance(entity)) {
                matching.add(entity);
            }
        }
        return matching;
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Collection getEntitiesByClasses(Class... types) {
        List<Entity> matching = new ArrayList<>();
        for (Entity entity : getEntities()) {
            for (Class type : types) {
                if (type.isInstance(entity)) {
                    matching.add(entity);
                    break;
                }
            }
        }
        return matching;
    }

    // --- Chunks -----------------------------------------------------------------------------

    @Override
    public Chunk getChunkAt(int x, int z) {
        return getChunkAt(x, z, true);
    }

    @Override
    public Chunk getChunkAt(int x, int z, boolean generate) {
        if (!server.isPrimaryThread()) {
            // Paper's getChunkAt is not guarded: off the server thread it waits for the server
            // thread to load the chunk (ServerChunkCache#getChunk joins a main-thread task). Here
            // the wait is the asynchronous load, so the server thread is never blocked by it.
            return getChunkAtAsync(x, z, generate, false).join();
        }
        return bridge.chunk(x, z, generate).map(server.objects()::chunk).orElse(null);
    }

    @Override
    public Chunk getChunkAt(Location location) {
        return getChunkAt(location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    @Override
    public CompletableFuture<Chunk> getChunkAtAsync(int x, int z, boolean gen, boolean urgent) {
        return bridge.chunkAsync(x, z, gen, urgent)
                .thenApply(chunk -> chunk.map(server.objects()::chunk).orElse(null));
    }

    @Override
    public boolean isChunkLoaded(int x, int z) {
        return bridge.isChunkLoaded(x, z);
    }

    @Override
    public boolean isChunkLoaded(Chunk chunk) {
        return bridge.isChunkLoaded(chunk.getX(), chunk.getZ());
    }

    @Override
    public Chunk[] getLoadedChunks() {
        AsyncGuard.racy(server, "World#getLoadedChunks");
        List<ChunkBridge> loaded = bridge.loadedChunks();
        Chunk[] chunks = new Chunk[loaded.size()];
        for (int i = 0; i < chunks.length; i++) {
            chunks[i] = server.objects().chunk(loaded.get(i));
        }
        return chunks;
    }

    @Override
    public void loadChunk(int x, int z) {
        loadChunk(x, z, true);
    }

    @Override
    public boolean loadChunk(int x, int z, boolean generate) {
        AsyncGuard.catchOp(server, AsyncGuard.CHUNK_LOAD);
        return bridge.chunk(x, z, generate).isPresent();
    }

    @Override
    public void loadChunk(Chunk chunk) {
        loadChunk(chunk.getX(), chunk.getZ(), true);
    }

    // --- Metadata ---------------------------------------------------------------------------

    @Override
    public void setMetadata(String key, MetadataValue value) {
        server.playerMetadata().setMetadata(bridge.uuid(), key, value);
    }

    @Override
    public List<MetadataValue> getMetadata(String key) {
        return server.playerMetadata().getMetadata(bridge.uuid(), key);
    }

    @Override
    public boolean hasMetadata(String key) {
        return server.playerMetadata().hasMetadata(bridge.uuid(), key);
    }

    @Override
    public void removeMetadata(String key, Plugin plugin) {
        server.playerMetadata().removeMetadata(bridge.uuid(), key, plugin);
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof World world && bridge.uuid().equals(world.getUID());
    }

    @Override
    public int hashCode() {
        return bridge.uuid().hashCode();
    }

    @Override
    public String toString() {
        return "CraftWorld{name=" + bridge.name() + "}";
    }

    // --- dropped items (ADR-020) ----------------------------------------------------------------

    private org.bukkit.entity.Item drop(Location at, ItemStack item) {
        if (item == null || item.getType().isAir()) {
            throw new IllegalArgumentException("Cannot drop an empty item stack");
        }
        dev.brms.eris.bridge.LocationRecord where =
                new dev.brms.eris.bridge.LocationRecord(
                        bridge.key(), at.getX(), at.getY(), at.getZ(), 0f, 0f);
        return server.bridge()
                .items()
                .dropItem(where, server.items().snapshotOf(item))
                .map(entity -> (org.bukkit.entity.Item) server.objects().entity(entity))
                .orElseThrow(() -> new IllegalStateException("The item could not be dropped"));
    }

    @Override
    public org.bukkit.entity.Item dropItem(Location location, ItemStack item) {
        Preconditions.checkArgument(location != null, "Location cannot be null");
        return drop(location, item);
    }

    @Override
    public org.bukkit.entity.Item dropItemNaturally(Location location, ItemStack item) {
        Preconditions.checkArgument(location != null, "Location cannot be null");
        java.util.concurrent.ThreadLocalRandom random =
                java.util.concurrent.ThreadLocalRandom.current();
        // As CraftWorld: each axis is shifted by a random 0.25 to 0.75 (the same quirk).
        Location at =
                location.clone()
                        .add(
                                random.nextDouble() * 0.5 + 0.25,
                                random.nextDouble() * 0.5 + 0.25,
                                random.nextDouble() * 0.5 + 0.25);
        return drop(at, item);
    }
}
