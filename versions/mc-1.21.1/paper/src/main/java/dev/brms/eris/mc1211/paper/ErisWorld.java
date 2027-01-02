// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import com.google.common.base.Preconditions;
import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockHit;
import dev.brms.eris.bridge.Box3d;
import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.ChunkCoord;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.ParticleBurst;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.RayFluids;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedWorld;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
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
 * the world name of a modded dimension is {@code namespace_path} (ADR-015).
 *
 * <p>Public and non-final only so the CraftBukkit facade (ADR-012) can extend it; the constructor
 * is protected and nothing here is meant for plugins.
 */
@SuppressWarnings({"unchecked", "this-escape"}) // erased stubs; subclasses are the facade
public class ErisWorld extends UnsupportedWorld {

    private static final long SLOW_CHUNK_SECONDS = 5;
    private static final AtomicBoolean SLOW_CHUNK_WARNED = new AtomicBoolean();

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

    // --- Blocks (ADR-022) -------------------------------------------------------------------

    private final org.bukkit.metadata.MetadataStoreBase<org.bukkit.block.Block> blockMetadata =
            new org.bukkit.metadata.MetadataStoreBase<>() {
                @Override
                protected String disambiguate(org.bukkit.block.Block block, String metadataKey) {
                    return block.getX()
                            + ":"
                            + block.getY()
                            + ":"
                            + block.getZ()
                            + ":"
                            + metadataKey;
                }
            };

    final org.bukkit.metadata.MetadataStoreBase<org.bukkit.block.Block> blockMetadata() {
        return blockMetadata;
    }

    /** Creates the block wrapper; the CraftBukkit facade overrides it (ADR-012). */
    protected org.bukkit.block.Block newBlock(int x, int y, int z) {
        return new ErisBlock(server, this, x, y, z);
    }

    /** The registry key of the biome, which a {@code Biome} constant cannot always name. */
    String biomeKeyAt(int x, int y, int z) {
        return bridge.biome(x, y, z);
    }

    /** Paper: the stored biome cell, never loading a chunk (ADR-022 Amendment E). */
    @Override
    public org.bukkit.block.Biome getBiome(int x, int y, int z) {
        return Blocks.biomeOf(bridge.biome(x, y, z));
    }

    @Override
    public org.bukkit.block.Biome getBiome(int x, int z) {
        return getBiome(x, 0, z);
    }

    @Override
    public org.bukkit.block.Biome getBiome(Location location) {
        return getBiome(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    /** As Paper: an unloaded chunk is left alone and the clients are not told (ADR-055). */
    @Override
    public void setBiome(int x, int y, int z, org.bukkit.block.Biome biome) {
        String key = biomeKey(biome);
        AsyncGuard.run(server, "World#setBiome", () -> bridge.setBiome(x, y, z, key));
    }

    /** The whole column, one write per biome cell. */
    @Override
    public void setBiome(int x, int z, org.bukkit.block.Biome biome) {
        String key = biomeKey(biome);
        AsyncGuard.run(
                server,
                "World#setBiome",
                () -> {
                    for (int y = bridge.minHeight(); y < bridge.maxHeight(); y += 4) {
                        bridge.setBiome(x, y, z, key);
                    }
                });
    }

    @Override
    public void setBiome(Location location, org.bukkit.block.Biome biome) {
        setBiome(location.getBlockX(), location.getBlockY(), location.getBlockZ(), biome);
    }

    private static String biomeKey(org.bukkit.block.Biome biome) {
        Preconditions.checkArgument(biome != null, "Biome cannot be null");
        Preconditions.checkArgument(
                biome != org.bukkit.block.Biome.CUSTOM, "Cannot set the biome to %s", biome);
        return biome.getKey().toString();
    }

    @Override
    public boolean refreshChunk(int chunkX, int chunkZ) {
        return server.writeOnMainThread("chunk refresh", () -> bridge.refreshChunk(chunkX, chunkZ));
    }

    @Override
    public org.bukkit.block.Block getBlockAt(int x, int y, int z) {
        return newBlock(x, y, z);
    }

    @Override
    public org.bukkit.block.Block getBlockAt(Location location) {
        return getBlockAt(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    /** This dimension's setting, or the server's {@code pvp} while none was made (ADR-058). */
    @Override
    public boolean getPVP() {
        AsyncGuard.racy(server, "World#getPVP");
        return bridge.pvpAllowed();
    }

    /** Per dimension, until the server stops, as on Paper. */
    @Override
    public void setPVP(boolean pvp) {
        AsyncGuard.run(server, "World#setPVP", () -> bridge.setPvpAllowed(pvp));
    }

    // --- World settings (ADR-058) -----------------------------------------------------------

    @Override
    public org.bukkit.Difficulty getDifficulty() {
        AsyncGuard.racy(server, "World#getDifficulty");
        return org.bukkit.Difficulty.valueOf(bridge.difficulty().name());
    }

    /**
     * The game keeps one difficulty, so only the overworld writes it (ADR-058); elsewhere a
     * different value is ignored with one WARN per world.
     */
    @Override
    public void setDifficulty(org.bukkit.Difficulty difficulty) {
        Preconditions.checkArgument(difficulty != null, "difficulty cannot be null");
        WorldBridge.Difficulty wanted = WorldBridge.Difficulty.valueOf(difficulty.name());
        AsyncGuard.run(
                server,
                "World#setDifficulty",
                () -> {
                    if (!bridge.setDifficulty(wanted) && bridge.isLoaded()) {
                        server.warnSharedDifficulty(bridge);
                    }
                });
    }

    /** Paper: neither raining nor thundering. */
    @Override
    public boolean isClearWeather() {
        return !hasStorm() && !isThundering();
    }

    @Override
    public double getCoordinateScale() {
        return bridge.coordinateScale();
    }

    @Override
    public boolean hasSkyLight() {
        return bridge.hasSkyLight();
    }

    @Override
    @SuppressWarnings("removal")
    public org.bukkit.WorldType getWorldType() {
        return bridge.isFlat() ? org.bukkit.WorldType.FLAT : org.bukkit.WorldType.NORMAL;
    }

    @Override
    public boolean canGenerateStructures() {
        return bridge.generatesStructures();
    }

    @Override
    public int getSeaLevel() {
        return bridge.seaLevel();
    }

    @Override
    public int getLogicalHeight() {
        return bridge.logicalHeight();
    }

    @Override
    public int getHighestBlockYAt(int x, int z) {
        return getHighestBlockYAt(x, z, org.bukkit.HeightMap.MOTION_BLOCKING);
    }

    @Override
    public int getHighestBlockYAt(Location location) {
        return getHighestBlockYAt(location.getBlockX(), location.getBlockZ());
    }

    @Override
    public int getHighestBlockYAt(int x, int z, org.bukkit.HeightMap heightMap) {
        if (heightMap == null) {
            throw new IllegalArgumentException("heightMap");
        }
        return bridge.highestBlockY(x, z, heightMap.name());
    }

    @Override
    public int getHighestBlockYAt(Location location, org.bukkit.HeightMap heightMap) {
        return getHighestBlockYAt(location.getBlockX(), location.getBlockZ(), heightMap);
    }

    @Override
    public org.bukkit.block.Block getHighestBlockAt(int x, int z) {
        return getBlockAt(x, getHighestBlockYAt(x, z), z);
    }

    @Override
    public org.bukkit.block.Block getHighestBlockAt(Location location) {
        return getHighestBlockAt(location.getBlockX(), location.getBlockZ());
    }

    @Override
    public org.bukkit.block.Block getHighestBlockAt(int x, int z, org.bukkit.HeightMap heightMap) {
        return getBlockAt(x, getHighestBlockYAt(x, z, heightMap), z);
    }

    @Override
    public org.bukkit.block.Block getHighestBlockAt(Location location, org.bukkit.HeightMap map) {
        return getHighestBlockAt(location.getBlockX(), location.getBlockZ(), map);
    }

    // As CraftRegionAccessor: the block reads of getBlockAt, by coordinates.

    @Override
    public org.bukkit.Material getType(int x, int y, int z) {
        return getBlockAt(x, y, z).getType();
    }

    @Override
    public org.bukkit.Material getType(Location location) {
        return getType(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    @Override
    public org.bukkit.block.data.BlockData getBlockData(int x, int y, int z) {
        return getBlockAt(x, y, z).getBlockData();
    }

    @Override
    public org.bukkit.block.data.BlockData getBlockData(Location location) {
        return getBlockData(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    @Override
    public org.bukkit.block.BlockState getBlockState(int x, int y, int z) {
        return getBlockAt(x, y, z).getState();
    }

    @Override
    public org.bukkit.block.BlockState getBlockState(Location location) {
        return getBlockState(location.getBlockX(), location.getBlockY(), location.getBlockZ());
    }

    @Override
    public io.papermc.paper.world.MoonPhase getMoonPhase() {
        return io.papermc.paper.world.MoonPhase.getPhase(getFullTime() / 24000L);
    }

    @Override
    public boolean isChunkGenerated(int x, int z) {
        AsyncGuard.catchOp(server, "chunk generated check");
        return bridge.isChunkGenerated(x, z);
    }

    private volatile ErisWorldBorder border;

    @Override
    public org.bukkit.WorldBorder getWorldBorder() {
        ErisWorldBorder existing = border;
        if (existing == null) {
            existing = border = new ErisWorldBorder(server, this, bridge.border());
        }
        return existing;
    }

    @Override
    public int getWeatherDuration() {
        return bridge.rainTime();
    }

    @Override
    public void setWeatherDuration(int duration) {
        AsyncGuard.run(server, "World#setWeatherDuration", () -> bridge.setRainTime(duration));
    }

    @Override
    public int getThunderDuration() {
        return bridge.thunderTime();
    }

    @Override
    public void setThunderDuration(int duration) {
        AsyncGuard.run(server, "World#setThunderDuration", () -> bridge.setThunderTime(duration));
    }

    // --- Level events (ADR-022 Amendment C) -----------------------------------------------------

    @Override
    public void playEffect(Location location, org.bukkit.Effect effect, int data) {
        playEffect(location, effect, data, 64);
    }

    /**
     * Paper's {@code CraftWorld#playEffect}: a level-event packet to each player of this world
     * within {@code radius} blocks (squared compare, done by the platform).
     */
    @Override
    public void playEffect(Location location, org.bukkit.Effect effect, int data, int radius) {
        EffectData.requireArg(effect != null, "Effect cannot be null");
        EffectData.requireArg(location != null, "Location cannot be null");
        EffectData.requireArg(location.getWorld() != null, "World of Location cannot be null");
        dev.brms.eris.bridge.LocationRecord where = server.objects().record(location);
        int id = effect.getId();
        AsyncGuard.run(
                server, "World#playEffect", () -> bridge.playLevelEvent(where, id, data, radius));
    }

    @Override
    public void playEffect(Location location, org.bukkit.Effect effect, Object data) {
        playEffect(location, effect, data, 64);
    }

    @Override
    public void playEffect(Location location, org.bukkit.Effect effect, Object data, int radius) {
        EffectData.requireArg(effect != null, "Effect cannot be null");
        playEffect(location, effect, EffectData.checked(server, effect, data), radius);
    }

    // --- Spawning, lightning, explosions ------------------------------------------------------

    @Override
    public Entity spawnEntity(Location location, org.bukkit.entity.EntityType type) {
        return spawnEntity(
                location, type, org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM);
    }

    @Override
    public Entity spawnEntity(
            Location location,
            org.bukkit.entity.EntityType type,
            org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason) {
        checkSpawn(location, type);
        return place(location, type, reason, null, true);
    }

    @Override
    public Entity spawnEntity(
            Location location, org.bukkit.entity.EntityType type, boolean randomizeData) {
        checkSpawn(location, type);
        return place(
                location,
                type,
                org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM,
                null,
                randomizeData);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Entity spawn(Location location, Class clazz) {
        return spawnClass(
                location,
                clazz,
                null,
                org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM,
                true);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Entity spawn(
            Location location,
            Class clazz,
            java.util.function.Consumer function,
            org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason) {
        return spawnClass(location, clazz, function, reason, true);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public Entity spawn(
            Location location,
            Class clazz,
            boolean randomizeData,
            java.util.function.Consumer function) {
        return spawnClass(
                location,
                clazz,
                function,
                org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM,
                randomizeData);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public LivingEntity spawn(
            Location location,
            Class clazz,
            org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason,
            boolean randomizeData,
            java.util.function.Consumer function) {
        if (reason == null) {
            throw new IllegalArgumentException("Spawn reason cannot be null");
        }
        return (LivingEntity) spawnClass(location, clazz, function, reason, randomizeData);
    }

    private static void checkSpawn(Location location, org.bukkit.entity.EntityType type) {
        if (location == null) {
            throw new IllegalArgumentException("Location cannot be null");
        }
        if (type == null) {
            throw new IllegalArgumentException("Entity type cannot be null");
        }
        if (type == org.bukkit.entity.EntityType.UNKNOWN
                || type == org.bukkit.entity.EntityType.PLAYER) {
            throw new IllegalArgumentException("Cannot spawn an entity for " + type);
        }
    }

    /**
     * The class overloads: the type whose API class is asked for, refused before anything is
     * spawned when Eris's wrapper of that type is not an instance of it. Block-attached entities
     * and dropped items are refused too: Paper picks a supporting face for the former and {@code
     * dropItem} is the way to the latter.
     */
    private Entity spawnClass(
            Location location,
            Class<?> clazz,
            java.util.function.Consumer<? super Entity> function,
            org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason,
            boolean randomizeData) {
        if (location == null) {
            throw new IllegalArgumentException("Location cannot be null");
        }
        if (clazz == null) {
            throw new IllegalArgumentException("Entity class cannot be null");
        }
        org.bukkit.entity.EntityType type = null;
        // Paper's CraftRegionAccessor#createEntity: Fireball stands for the large one, Minecart for
        // the rideable one.
        Class<?> wanted = clazz;
        if (clazz == org.bukkit.entity.Fireball.class) {
            wanted = org.bukkit.entity.LargeFireball.class;
        } else if (clazz == org.bukkit.entity.Minecart.class) {
            wanted = org.bukkit.entity.minecart.RideableMinecart.class;
        }
        for (org.bukkit.entity.EntityType candidate : org.bukkit.entity.EntityType.values()) {
            // A mod's constant has a placeholder class and never stands for a class (ADR-057).
            if (!ModdedEnums.isAdded(candidate) && candidate.getEntityClass() == wanted) {
                type = candidate;
            }
        }
        if (type == null
                || type == org.bukkit.entity.EntityType.UNKNOWN
                || type == org.bukkit.entity.EntityType.PLAYER) {
            throw new IllegalArgumentException("Cannot spawn an entity for " + clazz.getName());
        }
        boolean living = LivingEntity.class.isAssignableFrom(wanted);
        Class<?> wrapper =
                server.objects()
                        .wrapperClass(
                                type.getKey().toString(),
                                ErisObjects.fromApi(type.getEntityClass(), living),
                                living);
        if (org.bukkit.entity.Hanging.class.isAssignableFrom(wanted)
                || type == org.bukkit.entity.EntityType.ITEM
                || membersMissing(type)
                || wrapper == null
                || !clazz.isAssignableFrom(wrapper)) {
            throw Unsupported.method("World#spawn(Location, " + clazz.getSimpleName() + ".class)");
        }
        return place(location, type, reason, function, randomizeData);
    }

    /**
     * The types of ADR-071 W1 and W2, whose own members are not all implemented: a spawn by class
     * is for calling them, so it is refused before anything spawns, as before they had a wrapper.
     */
    private static boolean membersMissing(org.bukkit.entity.EntityType type) {
        String name = type.name();
        return name.equals("EXPERIENCE_ORB")
                || name.equals("VILLAGER")
                || name.equals("WANDERING_TRADER")
                || name.equals("COD")
                || name.equals("SALMON")
                || name.equals("TROPICAL_FISH")
                || name.equals("PUFFERFISH")
                || name.equals("TADPOLE")
                || name.equals("SLIME")
                || name.equals("MAGMA_CUBE")
                || name.equals("TURTLE")
                || name.equals("WITCH")
                || name.equals("WARDEN")
                || name.equals("PIGLIN")
                || name.equals("ENDER_DRAGON")
                || name.equals("SHEEP")
                || name.equals("STRIDER")
                || name.equals("SHULKER")
                || name.equals("ELDER_GUARDIAN")
                || name.equals("BAT")
                || name.equals("EVOKER")
                || name.equals("ILLUSIONER")
                || name.equals("SKELETON_HORSE")
                || name.equals("DRAGON_FIREBALL");
    }

    /**
     * The one path to the game. The entity goes to this world, whatever the location says. A spawn
     * with a function, or without randomized data, is created, given to the function and then
     * added, in Paper's order (ADR-051); a plain one is a single call to the game.
     */
    private Entity place(
            Location location,
            org.bukkit.entity.EntityType type,
            org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason,
            java.util.function.Consumer<? super Entity> function,
            boolean randomizeData) {
        location.checkFinite();
        AsyncGuard.catchOp(server, "entity add");
        String key = type.getKey().asString();
        LocationRecord at =
                new LocationRecord(
                        bridge.key(),
                        location.getX(),
                        location.getY(),
                        location.getZ(),
                        location.getYaw(),
                        location.getPitch());
        org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason why =
                reason == null
                        ? org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason.CUSTOM
                        : reason;
        if (function == null && randomizeData) {
            var previous = PluginSpawn.begin(why);
            try {
                Entity spawned =
                        bridge.spawnEntity(at, key).map(server.objects()::entity).orElse(null);
                detachIfRefused(spawned);
                return spawned;
            } finally {
                PluginSpawn.end(previous);
            }
        }
        EntityBridge created = bridge.createEntity(at, key, randomizeData).orElse(null);
        return created == null ? null : add(created, why, function);
    }

    /**
     * The entity counts as on its way in until the add is over, so the function and the spawn hook
     * may mount it. One whose function throws is never added.
     */
    private Entity add(
            EntityBridge created,
            org.bukkit.event.entity.CreatureSpawnEvent.SpawnReason reason,
            java.util.function.Consumer<? super Entity> function) {
        // The wrapper holds the bridge object, which holds the entity until it is added.
        Entity entity = server.objects().entity(created);
        PendingSpawns pending = server.objects().pendingSpawns();
        pending.begin(created);
        try {
            if (function != null) {
                function.accept(entity);
            }
            // A spawn inside the function may have added it already, as a rider of its vehicle:
            // Paper's second add is then a logged no-op, the bridge's throws.
            if (!created.isInWorld()) {
                var previous = PluginSpawn.begin(reason);
                try {
                    bridge.addEntity(created);
                } finally {
                    PluginSpawn.end(previous);
                }
            }
        } finally {
            boolean added = created.isInWorld();
            pending.finish(created, added);
            if (!added && entity instanceof ErisEntity refused) {
                refused.notAdded(); // Paper hands such an entity back with isValid() false
            }
        }
        return entity;
    }

    /** A plugin's entity the game did not take in (a mod's late veto): nothing stays attached. */
    private static void detachIfRefused(Entity spawned) {
        if (spawned instanceof ErisEntity entity && !entity.entityBridge().isInWorld()) {
            PendingSpawns.detach(entity.entityBridge());
        }
    }

    private org.bukkit.entity.LightningStrike lightning(Location location, boolean effect) {
        if (location == null) {
            throw new IllegalArgumentException("location");
        }
        AsyncGuard.catchOp(server, "lightning strike");
        // A refused bolt is returned too, as on Paper; the event marked its wrapper.
        return bridge.strikeLightning(server.objects().record(location), effect)
                .map(bolt -> (org.bukkit.entity.LightningStrike) server.objects().entity(bolt))
                .orElse(null);
    }

    @Override
    public org.bukkit.entity.LightningStrike strikeLightning(Location location) {
        return lightning(location, false);
    }

    @Override
    public org.bukkit.entity.LightningStrike strikeLightningEffect(Location location) {
        return lightning(location, true);
    }

    /**
     * As {@code CraftWorld$4} of build 133: {@code isSilent} is ignored and the strike sounds as
     * any other.
     */
    @SuppressWarnings({"deprecation", "removal"})
    private final org.bukkit.World.Spigot spigot =
            new org.bukkit.World.Spigot() {
                @Override
                public org.bukkit.entity.LightningStrike strikeLightning(
                        Location location, boolean isSilent) {
                    return ErisWorld.this.strikeLightning(location);
                }

                @Override
                public org.bukkit.entity.LightningStrike strikeLightningEffect(
                        Location location, boolean isSilent) {
                    return ErisWorld.this.strikeLightningEffect(location);
                }
            };

    @SuppressWarnings({"deprecation", "removal"})
    @Override
    public org.bukkit.World.Spigot spigot() {
        return spigot;
    }

    @Override
    public boolean createExplosion(double x, double y, double z, float power) {
        return createExplosion(x, y, z, power, false, true);
    }

    @Override
    public boolean createExplosion(double x, double y, double z, float power, boolean setFire) {
        return createExplosion(x, y, z, power, setFire, true);
    }

    @Override
    public boolean createExplosion(
            double x, double y, double z, float power, boolean setFire, boolean breakBlocks) {
        return createExplosion(x, y, z, power, setFire, breakBlocks, null);
    }

    @Override
    public boolean createExplosion(
            double x,
            double y,
            double z,
            float power,
            boolean setFire,
            boolean breakBlocks,
            Entity source) {
        AsyncGuard.catchOp(server, "explosion");
        dev.brms.eris.bridge.EntityBridge sourceBridge =
                source instanceof ErisEntity eris ? eris.entityBridge() : null;
        return bridge.explode(
                new LocationRecord(bridge.key(), x, y, z, 0, 0),
                power,
                setFire,
                breakBlocks,
                sourceBridge);
    }

    @Override
    public boolean createExplosion(Location loc, float power) {
        return createExplosion(loc.getX(), loc.getY(), loc.getZ(), power);
    }

    @Override
    public boolean createExplosion(Location loc, float power, boolean setFire) {
        return createExplosion(loc.getX(), loc.getY(), loc.getZ(), power, setFire);
    }

    @Override
    public boolean createExplosion(
            Location loc, float power, boolean setFire, boolean breakBlocks) {
        return createExplosion(loc.getX(), loc.getY(), loc.getZ(), power, setFire, breakBlocks);
    }

    @Override
    public boolean createExplosion(
            Location loc, float power, boolean setFire, boolean breakBlocks, Entity source) {
        return createExplosion(
                loc.getX(), loc.getY(), loc.getZ(), power, setFire, breakBlocks, source);
    }

    // --- Game rules -------------------------------------------------------------------------

    @Override
    public String getGameRuleValue(String rule) {
        return rule == null ? null : bridge.gameRule(rule).orElse(null);
    }

    @Override
    public boolean isGameRule(String rule) {
        Preconditions.checkArgument(rule != null, "String rule cannot be null");
        Preconditions.checkArgument(!rule.isEmpty(), "String rule cannot be empty");
        return bridge.gameRule(rule).isPresent();
    }

    /**
     * The names of the game rules the API knows, sorted. Known difference from Paper: a rule a mod
     * registers is not listed, as the bridge only reads a rule by name.
     */
    @Override
    @SuppressWarnings("removal")
    public String[] getGameRules() {
        return java.util.Arrays.stream(GameRule.values())
                .map(GameRule::getName)
                .filter(name -> bridge.gameRule(name).isPresent())
                .sorted()
                .toArray(String[]::new);
    }

    /** The game keeps one set of rules: a change shows in every world (ADR-055). */
    @Override
    public boolean setGameRuleValue(String rule, String value) {
        if (rule == null || value == null) {
            return false;
        }
        return server.writeOnMainThread("game rule change", () -> writeGameRule(rule, value));
    }

    @Override
    @SuppressWarnings("rawtypes") // the erased signature of the generated stubs
    public boolean setGameRule(GameRule rule, Object newValue) {
        Preconditions.checkArgument(rule != null, "GameRule cannot be null");
        Preconditions.checkArgument(newValue != null, "GameRule value cannot be null");
        return server.writeOnMainThread(
                "game rule change", () -> writeGameRule(rule.getName(), String.valueOf(newValue)));
    }

    /** The platform asks {@code WorldGameRuleChangeEvent} first and writes what it ends with. */
    private boolean writeGameRule(String name, String value) {
        if (!isGameRule(name)) {
            return false;
        }
        return bridge.setGameRule(name, value);
    }

    /**
     * Only the overworld keeps spawn chunks in the game NeoForge runs, for as long as {@code
     * spawnChunkRadius} is above 0.
     */
    @Override
    public boolean getKeepSpawnInMemory() {
        return bridge.key().equals("minecraft:overworld")
                && bridge.gameRule("spawnChunkRadius").map(Integer::parseInt).orElse(0) > 0;
    }

    // --- Generation and storage -------------------------------------------------------------

    /** Null: Eris gives no world a plugin generator. */
    @Override
    public org.bukkit.generator.ChunkGenerator getGenerator() {
        return null;
    }

    /** Null: Eris gives no world a plugin biome provider. */
    @Override
    public org.bukkit.generator.BiomeProvider getBiomeProvider() {
        return null;
    }

    /**
     * The folder of the dimension in the game's layout: the level folder for the overworld, {@code
     * DIM-1}, {@code DIM1} and {@code dimensions/<namespace>/<path>} inside it for the others.
     * Known difference from Paper, whose nether and end are folders next to the overworld's
     * (ADR-015).
     */
    @Override
    public java.io.File getWorldFolder() {
        return bridge.folder().toFile();
    }

    /**
     * The game keeps spawn chunks by the shared rule {@code spawnChunkRadius} (ADR-058), so only
     * the overworld writes it: {@code false} sets 0, and {@code true} restores the default only
     * when the rule is 0, to keep a larger radius.
     */
    @Override
    public void setKeepSpawnInMemory(boolean keepLoaded) {
        if (!bridge.key().equals("minecraft:overworld")) {
            return;
        }
        AsyncGuard.run(
                server,
                "World#setKeepSpawnInMemory",
                () -> {
                    if (!keepLoaded) {
                        writeGameRule("spawnChunkRadius", "0");
                    } else if (!getKeepSpawnInMemory()) {
                        bridge.gameRuleDefault("spawnChunkRadius")
                                .ifPresent(value -> writeGameRule("spawnChunkRadius", value));
                    }
                });
    }

    @Override
    @SuppressWarnings("rawtypes") // the erased signature of the generated stubs
    public Object getGameRuleDefault(GameRule rule) {
        Preconditions.checkArgument(rule != null, "GameRule cannot be null");
        return ruleValue(rule, bridge.gameRuleDefault(rule.getName()).orElse(null));
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Object getGameRuleValue(GameRule rule) {
        if (rule == null) {
            throw new IllegalArgumentException("GameRule cannot be null");
        }
        return ruleValue(rule, bridge.gameRule(rule.getName()).orElse(null));
    }

    @SuppressWarnings("rawtypes")
    private static Object ruleValue(GameRule rule, String raw) {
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
    public int getPlayerCount() {
        AsyncGuard.racy(server, "World#getPlayerCount");
        return bridge.players().size();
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
    @SuppressWarnings({"rawtypes", "deprecation"})
    public Collection getEntitiesByClass(Class... types) {
        return getEntitiesByClasses(types);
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

    // --- Nearby entities --------------------------------------------------------------------

    @Override
    @SuppressWarnings("rawtypes")
    public Collection getNearbyEntities(Location location, double x, double y, double z) {
        return getNearbyEntities(location, x, y, z, null);
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Collection getNearbyEntities(
            Location location, double x, double y, double z, java.util.function.Predicate filter) {
        Preconditions.checkArgument(location != null, "Location cannot be null");
        Preconditions.checkArgument(
                this.equals(location.getWorld()), "Location cannot be in a different world");
        return getNearbyEntities(org.bukkit.util.BoundingBox.of(location, x, y, z), filter);
    }

    @Override
    @SuppressWarnings("rawtypes")
    public Collection getNearbyEntities(org.bukkit.util.BoundingBox box) {
        return getNearbyEntities(box, null);
    }

    /** Guarded as Paper's {@code AsyncCatcher.catchOp("getNearbyEntities")}, before the check. */
    @Override
    @SuppressWarnings("rawtypes")
    public Collection getNearbyEntities(
            org.bukkit.util.BoundingBox box, java.util.function.Predicate filter) {
        AsyncGuard.catchOp(server, "getNearbyEntities");
        Preconditions.checkArgument(box != null, "BoundingBox cannot be null");
        List<Entity> nearby = new ArrayList<>();
        if (Double.isNaN(box.getMinX() + box.getMinY() + box.getMinZ())
                || Double.isNaN(box.getMaxX() + box.getMaxY() + box.getMaxZ())) {
            return nearby;
        }
        Vec3d min = corner(box.getMinX(), box.getMinY(), box.getMinZ());
        Vec3d max = corner(box.getMaxX(), box.getMaxY(), box.getMaxZ());
        for (EntityBridge found : bridge.entitiesIntersecting(min, max)) {
            Entity entity = server.objects().entity(found);
            if (filter == null || filter.test(entity)) {
                nearby.add(entity);
            }
        }
        return nearby;
    }

    /** The bridge's vectors are finite: an infinite side becomes the last finite value. */
    private static Vec3d corner(double x, double y, double z) {
        return new Vec3d(finite(x), finite(y), finite(z));
    }

    private static double finite(double value) {
        return Double.isInfinite(value) ? Math.copySign(Double.MAX_VALUE, value) : value;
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
            Chunk chunk = awaitChunk(getChunkAtAsync(x, z, generate, false));
            // The platform throws for a load the stop abandoned. No chunk where one was to be
            // generated is a failed load or an unloaded world: Paper's answer for it.
            if (chunk == null && generate) {
                throw new IllegalStateException("Chunk not loaded when requested");
            }
            return chunk;
        }
        return bridge.chunk(x, z, generate).map(server.objects()::chunk).orElse(null);
    }

    /** Waits without a time limit, as Paper; a wait past five seconds is reported once. */
    private Chunk awaitChunk(CompletableFuture<Chunk> load) {
        long warnAt = System.nanoTime() + TimeUnit.SECONDS.toNanos(SLOW_CHUNK_SECONDS);
        boolean interrupted = false;
        try {
            for (long left; (left = warnAt - System.nanoTime()) > 0; ) {
                try {
                    return load.get(left, TimeUnit.NANOSECONDS);
                } catch (TimeoutException e) {
                    break;
                } catch (InterruptedException e) {
                    interrupted = true; // the wait goes on, and the flag is restored below
                } catch (ExecutionException e) {
                    return load.join(); // throws it
                }
            }
            if (!load.isDone() && SLOW_CHUNK_WARNED.compareAndSet(false, true)) {
                server.getLogger()
                        .warning(
                                "A getChunkAt off the server thread is still waiting after "
                                        + SLOW_CHUNK_SECONDS
                                        + " s at "
                                        + callSite()
                                        + " (thread "
                                        + Thread.currentThread().getName()
                                        + "): it waits for the server thread to load the chunk (reported"
                                        + " once)");
            }
            return load.join();
        } finally {
            if (interrupted) {
                Thread.currentThread().interrupt();
            }
        }
    }

    private static String callSite() {
        return StackWalker.getInstance()
                .walk(frames ->
                        frames.filter(f ->
                                        !f.getClassName().startsWith("dev.brms.eris.")
                                                && !f.getClassName().startsWith("java.")
                                                && !f.getClassName().startsWith("org.bukkit.")
                                                && !f.getClassName().startsWith("jdk."))
                                .findFirst()
                                .map(f ->
                                        f.getClassName()
                                                + "#"
                                                + f.getMethodName()
                                                + ":"
                                                + f.getLineNumber())
                                .orElse("unknown"));
    }

    @Override
    public Chunk getChunkAt(Location location) {
        return getChunkAt(location.getBlockX() >> 4, location.getBlockZ() >> 4);
    }

    @Override
    public Chunk getChunkAt(org.bukkit.block.Block block) {
        Preconditions.checkArgument(block != null, "null block");
        return getChunkAt(block.getX() >> 4, block.getZ() >> 4);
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

    // --- Rays and collisions (ADR-066) ----------------------------------------------------------

    @Override
    public org.bukkit.util.RayTraceResult rayTraceEntities(
            Location start, org.bukkit.util.Vector direction, double maxDistance) {
        return rayTraceEntities(start, direction, maxDistance, 0.0, null);
    }

    @Override
    public org.bukkit.util.RayTraceResult rayTraceEntities(
            Location start, org.bukkit.util.Vector direction, double maxDistance, double raySize) {
        return rayTraceEntities(start, direction, maxDistance, raySize, null);
    }

    @Override
    @SuppressWarnings("rawtypes")
    public org.bukkit.util.RayTraceResult rayTraceEntities(
            Location start,
            org.bukkit.util.Vector direction,
            double maxDistance,
            java.util.function.Predicate filter) {
        return rayTraceEntities(start, direction, maxDistance, 0.0, filter);
    }

    @Override
    @SuppressWarnings("rawtypes")
    public org.bukkit.util.RayTraceResult rayTraceEntities(
            Location start,
            org.bukkit.util.Vector direction,
            double maxDistance,
            double raySize,
            java.util.function.Predicate filter) {
        return rayTraceEntities(
                (io.papermc.paper.math.Position) start, direction, maxDistance, raySize, filter);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public org.bukkit.util.RayTraceResult rayTraceEntities(
            io.papermc.paper.math.Position start,
            org.bukkit.util.Vector direction,
            double maxDistance,
            double raySize,
            java.util.function.Predicate filter) {
        Rays.check(this, start, direction);
        if (!Rays.hasLength(maxDistance)) {
            return null;
        }
        org.bukkit.util.Vector from = start.toVector();
        org.bukkit.util.BoundingBox area =
                org.bukkit.util.BoundingBox.of(from, from)
                        .expandDirectional(Rays.span(direction, maxDistance))
                        .expand(raySize);
        return Rays.nearest(getNearbyEntities(area, filter), from, direction, maxDistance, raySize);
    }

    @Override
    public org.bukkit.util.RayTraceResult rayTraceBlocks(
            Location start, org.bukkit.util.Vector direction, double maxDistance) {
        return rayTraceBlocks(
                start, direction, maxDistance, org.bukkit.FluidCollisionMode.NEVER, false);
    }

    @Override
    public org.bukkit.util.RayTraceResult rayTraceBlocks(
            Location start,
            org.bukkit.util.Vector direction,
            double maxDistance,
            org.bukkit.FluidCollisionMode fluidCollisionMode) {
        return rayTraceBlocks(start, direction, maxDistance, fluidCollisionMode, false);
    }

    @Override
    public org.bukkit.util.RayTraceResult rayTraceBlocks(
            Location start,
            org.bukkit.util.Vector direction,
            double maxDistance,
            org.bukkit.FluidCollisionMode fluidCollisionMode,
            boolean ignorePassableBlocks) {
        return rayTraceBlocks(
                (io.papermc.paper.math.Position) start,
                direction,
                maxDistance,
                fluidCollisionMode,
                ignorePassableBlocks,
                null);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public org.bukkit.util.RayTraceResult rayTraceBlocks(
            io.papermc.paper.math.Position start,
            org.bukkit.util.Vector direction,
            double maxDistance,
            org.bukkit.FluidCollisionMode fluidCollisionMode,
            boolean ignorePassableBlocks,
            java.util.function.Predicate filter) {
        Rays.check(this, start, direction);
        Preconditions.checkArgument(
                fluidCollisionMode != null, "FluidCollisionMode cannot be null");
        if (!Rays.hasLength(maxDistance)) {
            return null;
        }
        org.bukkit.util.Vector span = Rays.span(direction, maxDistance);
        Vec3d from = new Vec3d(start.x(), start.y(), start.z());
        Vec3d to =
                new Vec3d(
                        start.x() + span.getX(), start.y() + span.getY(), start.z() + span.getZ());
        RayFluids fluids = RayFluids.valueOf(fluidCollisionMode.name());
        java.util.function.Predicate<BlockCoord> blocks =
                filter == null ? null : at -> filter.test(getBlockAt(at.x(), at.y(), at.z()));
        return server.readOnMainThread(
                        "ray trace",
                        () -> bridge.rayTraceBlocks(from, to, fluids, ignorePassableBlocks, blocks))
                .map(this::rayResult)
                .orElse(null);
    }

    private org.bukkit.util.RayTraceResult rayResult(BlockHit hit) {
        Vec3d at = hit.position();
        BlockCoord block = hit.block();
        return new org.bukkit.util.RayTraceResult(
                new org.bukkit.util.Vector(at.x(), at.y(), at.z()),
                getBlockAt(block.x(), block.y(), block.z()),
                org.bukkit.block.BlockFace.valueOf(hit.side().name()));
    }

    @Override
    @SuppressWarnings("rawtypes")
    public org.bukkit.util.RayTraceResult rayTrace(
            Location start,
            org.bukkit.util.Vector direction,
            double maxDistance,
            org.bukkit.FluidCollisionMode fluidCollisionMode,
            boolean ignorePassableBlocks,
            double raySize,
            java.util.function.Predicate filter) {
        return rayTrace(
                (io.papermc.paper.math.Position) start,
                direction,
                maxDistance,
                fluidCollisionMode,
                ignorePassableBlocks,
                raySize,
                filter,
                null);
    }

    /** As Paper: an entity counts only when it is nearer than the block the ray hits. */
    @Override
    @SuppressWarnings("rawtypes")
    public org.bukkit.util.RayTraceResult rayTrace(
            io.papermc.paper.math.Position start,
            org.bukkit.util.Vector direction,
            double maxDistance,
            org.bukkit.FluidCollisionMode fluidCollisionMode,
            boolean ignorePassableBlocks,
            double raySize,
            java.util.function.Predicate filter,
            java.util.function.Predicate blockFilter) {
        org.bukkit.util.RayTraceResult block =
                rayTraceBlocks(
                        start,
                        direction,
                        maxDistance,
                        fluidCollisionMode,
                        ignorePassableBlocks,
                        blockFilter);
        org.bukkit.util.Vector from = start.toVector();
        double limit = block == null ? maxDistance : from.distance(block.getHitPosition());
        org.bukkit.util.RayTraceResult entity =
                rayTraceEntities(start, direction, limit, raySize, filter);
        if (block == null) {
            return entity;
        }
        return entity != null && from.distanceSquared(entity.getHitPosition()) < limit * limit
                ? entity
                : block;
    }

    /** As Paper: at most 128 blocks, through collision shapes, fluids ignored. */
    @Override
    public boolean lineOfSightExists(Location from, Location to) {
        Preconditions.checkArgument(
                from != null, "from parameter in lineOfSightExists cannot be null");
        Preconditions.checkArgument(to != null, "to parameter in lineOfSightExists cannot be null");
        if (from.getWorld() != to.getWorld()) {
            return false;
        }
        Vec3d start = new Vec3d(from.getX(), from.getY(), from.getZ());
        Vec3d end = new Vec3d(to.getX(), to.getY(), to.getZ());
        double dx = end.x() - start.x();
        double dy = end.y() - start.y();
        double dz = end.z() - start.z();
        if (dx * dx + dy * dy + dz * dz > 128.0 * 128.0) {
            return false;
        }
        return server.readOnMainThread(
                        "line of sight",
                        () -> bridge.rayTraceBlocks(start, end, RayFluids.NEVER, true, null))
                .isEmpty();
    }

    @Override
    public boolean hasCollisionsIn(org.bukkit.util.BoundingBox boundingBox) {
        Box3d box =
                new Box3d(
                        corner(boundingBox.getMinX(), boundingBox.getMinY(), boundingBox.getMinZ()),
                        corner(
                                boundingBox.getMaxX(),
                                boundingBox.getMaxY(),
                                boundingBox.getMaxZ()));
        return server.readOnMainThread("collision check", () -> bridge.hasCollisions(box));
    }

    // --- Particles (ADR-066) --------------------------------------------------------------------

    private void particles(
            org.bukkit.Particle particle,
            List<Player> receivers,
            Player source,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {
        ParticleBurst burst =
                Particles.burst(
                        server, particle, x, y, z, count, offsetX, offsetY, offsetZ, extra, data,
                        force);
        List<PlayerBridge> targets =
                receivers == null
                        ? null
                        : receivers.stream()
                                .map(server.objects()::bridgeOf)
                                .filter(java.util.Objects::nonNull)
                                .toList();
        PlayerBridge from = source == null ? null : server.objects().bridgeOf(source);
        AsyncGuard.run(
                server, "World#spawnParticle", () -> bridge.spawnParticles(burst, targets, from));
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle, double x, double y, double z, int count) {
        particles(particle, null, null, x, y, z, count, 0, 0, 0, 1, null, false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ) {
        particles(particle, null, null, x, y, z, count, offsetX, offsetY, offsetZ, 1, null, false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra) {
        particles(
                particle, null, null, x, y, z, count, offsetX, offsetY, offsetZ, extra, null,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {
        particles(
                particle, null, null, x, y, z, count, offsetX, offsetY, offsetZ, extra, data,
                force);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            Object data) {
        particles(particle, null, null, x, y, z, count, offsetX, offsetY, offsetZ, 1, data, false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle, double x, double y, double z, int count, Object data) {
        particles(particle, null, null, x, y, z, count, 0, 0, 0, 1, data, false);
    }

    @Override
    public void spawnParticle(org.bukkit.Particle particle, Location location, int count) {
        particles(
                particle,
                null,
                null,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                0,
                0,
                0,
                1,
                null,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ) {
        particles(
                particle,
                null,
                null,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                1,
                null,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra) {
        particles(
                particle,
                null,
                null,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                extra,
                null,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data) {
        particles(
                particle,
                null,
                null,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                extra,
                data,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {
        particles(
                particle,
                null,
                null,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                extra,
                data,
                force);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle,
            Location location,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            Object data) {
        particles(
                particle,
                null,
                null,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                offsetX,
                offsetY,
                offsetZ,
                1,
                data,
                false);
    }

    @Override
    public void spawnParticle(
            org.bukkit.Particle particle, Location location, int count, Object data) {
        particles(
                particle,
                null,
                null,
                location.getX(),
                location.getY(),
                location.getZ(),
                count,
                0,
                0,
                0,
                1,
                data,
                false);
    }

    @Override
    @SuppressWarnings({"unchecked", "rawtypes"})
    public void spawnParticle(
            org.bukkit.Particle particle,
            List receivers,
            Player source,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            Object data,
            boolean force) {
        particles(
                particle, receivers, source, x, y, z, count, offsetX, offsetY, offsetZ, extra, data,
                force);
    }

    /** The API's default forces the particles; Paper's {@code CraftWorld} does not (ADR-066). */
    @Override
    public <T> void spawnParticle(
            org.bukkit.Particle particle,
            double x,
            double y,
            double z,
            int count,
            double offsetX,
            double offsetY,
            double offsetZ,
            double extra,
            T data) {
        particles(
                particle, null, null, x, y, z, count, offsetX, offsetY, offsetZ, extra, data,
                false);
    }

    // --- Trees and block writes (ADR-066) -------------------------------------------------------

    /** As Paper's {@code rand}: one generator for the calls that give none. */
    private static final java.util.Random TREE_RANDOM = new java.util.Random();

    @Override
    public boolean generateTree(Location location, org.bukkit.TreeType type) {
        return generateTree(location, TREE_RANDOM, type);
    }

    @Override
    public boolean generateTree(
            Location location, java.util.Random random, org.bukkit.TreeType type) {
        int x = location.getBlockX();
        int y = location.getBlockY();
        int z = location.getBlockZ();
        String feature = Trees.featureKey(type);
        return server.writeOnMainThread(
                "tree generation", () -> bridge.placeFeature(x, y, z, feature, random));
    }

    @Override
    public void setType(int x, int y, int z, org.bukkit.Material material) {
        getBlockAt(x, y, z).setType(material);
    }

    @Override
    public void setType(Location location, org.bukkit.Material material) {
        setType(location.getBlockX(), location.getBlockY(), location.getBlockZ(), material);
    }

    @Override
    public void setBlockData(int x, int y, int z, org.bukkit.block.data.BlockData data) {
        getBlockAt(x, y, z).setBlockData(data);
    }

    @Override
    public void setBlockData(Location location, org.bukkit.block.data.BlockData data) {
        setBlockData(location.getBlockX(), location.getBlockY(), location.getBlockZ(), data);
    }

    // --- Forced chunks (ADR-066) ----------------------------------------------------------------

    @Override
    public boolean isChunkForceLoaded(int x, int z) {
        return forcedChunks().contains(new ChunkCoord(x, z));
    }

    @Override
    public void setChunkForceLoaded(int x, int z, boolean forced) {
        AsyncGuard.run(
                server, "World#setChunkForceLoaded", () -> bridge.setChunkForced(x, z, forced));
    }

    @Override
    public Collection<Chunk> getForceLoadedChunks() {
        return forcedChunks().stream()
                .map(chunk -> getChunkAt(chunk.x(), chunk.z()))
                .collect(java.util.stream.Collectors.toUnmodifiableSet());
    }

    private List<ChunkCoord> forcedChunks() {
        return server.readOnMainThread("forced chunk read", bridge::forcedChunks);
    }

    // --- Chunk tickets of plugins (ADR-066 Amendment A) -----------------------------------------

    @Override
    public boolean addPluginChunkTicket(int x, int z, Plugin plugin) {
        Preconditions.checkArgument(plugin != null, "null plugin");
        Preconditions.checkArgument(server.mayHoldTickets(plugin), "plugin is not enabled");
        String owner = plugin.getName();
        // Checked again where it runs: a queued call may come after the plugin's release.
        return server.readOnMainThread(
                "plugin chunk ticket",
                () -> server.mayHoldTickets(plugin) && bridge.addPluginTicket(x, z, owner));
    }

    @Override
    public boolean removePluginChunkTicket(int x, int z, Plugin plugin) {
        Preconditions.checkNotNull(plugin, "null plugin");
        String owner = plugin.getName();
        return server.readOnMainThread(
                "plugin chunk ticket", () -> bridge.removePluginTicket(x, z, owner));
    }

    @Override
    public void removePluginChunkTickets(Plugin plugin) {
        Preconditions.checkNotNull(plugin, "null plugin");
        String owner = plugin.getName();
        AsyncGuard.run(
                server, "World#removePluginChunkTickets", () -> bridge.removePluginTickets(owner));
    }

    @Override
    public Collection<Plugin> getPluginChunkTickets(int x, int z) {
        List<Plugin> plugins = new ArrayList<>();
        for (String owner : bridge.pluginTicketOwners(x, z)) {
            Plugin plugin = server.ticketOwner(owner);
            if (plugin != null) {
                plugins.add(plugin);
            }
        }
        return List.copyOf(plugins);
    }

    @Override
    public Map<Plugin, Collection<Chunk>> getPluginChunkTickets() {
        // A server thread call, as getChunkAt: a chunk of the list may have to be loaded.
        return server.readOnMainThread(
                "plugin chunk ticket list",
                () -> {
                    Map<Plugin, Collection<Chunk>> tickets = new LinkedHashMap<>();
                    bridge.pluginTickets()
                            .forEach((owner, chunks) -> {
                                Plugin plugin = server.ticketOwner(owner);
                                if (plugin != null) {
                                    tickets.put(
                                            plugin,
                                            chunks.stream()
                                                    .map(c -> getChunkAt(c.x(), c.z()))
                                                    .toList());
                                }
                            });
                    return Collections.unmodifiableMap(tickets);
                });
    }

    // --- Dimension and spawning (ADR-066) -------------------------------------------------------

    @Override
    public boolean isNatural() {
        return bridge.dimensionTraits().natural();
    }

    @Override
    public boolean isBedWorks() {
        return bridge.dimensionTraits().bedWorks();
    }

    @Override
    public boolean isRespawnAnchorWorks() {
        return bridge.dimensionTraits().respawnAnchorWorks();
    }

    @Override
    public boolean isPiglinSafe() {
        return bridge.dimensionTraits().piglinSafe();
    }

    @Override
    public boolean isUltraWarm() {
        return bridge.dimensionTraits().ultraWarm();
    }

    @Override
    public boolean hasCeiling() {
        return bridge.dimensionTraits().hasCeiling();
    }

    @Override
    public boolean hasRaids() {
        return bridge.dimensionTraits().hasRaids();
    }

    @Override
    public boolean isFixedTime() {
        return bridge.dimensionTraits().fixedTime();
    }

    @Override
    public boolean isDayTime() {
        AsyncGuard.racy(server, "World#isDayTime");
        return bridge.isDay();
    }

    @Override
    public boolean isHardcore() {
        return bridge.isHardcore();
    }

    @Override
    public boolean getAllowMonsters() {
        AsyncGuard.racy(server, "World#getAllowMonsters");
        return bridge.spawnsMonsters();
    }

    @Override
    public boolean getAllowAnimals() {
        AsyncGuard.racy(server, "World#getAllowAnimals");
        return bridge.spawnsAnimals();
    }

    @Override
    public void setSpawnFlags(boolean allowMonsters, boolean allowAnimals) {
        AsyncGuard.run(
                server,
                "World#setSpawnFlags",
                () -> bridge.setSpawnFlags(allowMonsters, allowAnimals));
    }

    // Spawn limits and ticks per spawn: the game has none per dimension, so bukkit.yml answers, as
    // for the server.

    private static org.bukkit.entity.SpawnCategory limited(
            org.bukkit.entity.SpawnCategory category) {
        Preconditions.checkArgument(category != null, "SpawnCategory cannot be null");
        Preconditions.checkArgument(
                category != org.bukkit.entity.SpawnCategory.MISC,
                "SpawnCategory.%s are not supported",
                category);
        return category;
    }

    @Override
    public int getSpawnLimit(org.bukkit.entity.SpawnCategory category) {
        return server.getSpawnLimit(limited(category));
    }

    @Override
    public long getTicksPerSpawns(org.bukkit.entity.SpawnCategory category) {
        return server.getTicksPerSpawns(limited(category));
    }

    @Override
    public int getMonsterSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.MONSTER);
    }

    @Override
    public long getTicksPerMonsterSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.MONSTER);
    }

    @Override
    public int getAnimalSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.ANIMAL);
    }

    @Override
    public long getTicksPerAnimalSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.ANIMAL);
    }

    @Override
    public int getWaterAnimalSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.WATER_ANIMAL);
    }

    @Override
    public long getTicksPerWaterSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.WATER_ANIMAL);
    }

    @Override
    public int getWaterAmbientSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.WATER_AMBIENT);
    }

    @Override
    public long getTicksPerWaterAmbientSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.WATER_AMBIENT);
    }

    @Override
    public int getWaterUndergroundCreatureSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.WATER_UNDERGROUND_CREATURE);
    }

    @Override
    public long getTicksPerWaterUndergroundCreatureSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.WATER_UNDERGROUND_CREATURE);
    }

    @Override
    public int getAmbientSpawnLimit() {
        return getSpawnLimit(org.bukkit.entity.SpawnCategory.AMBIENT);
    }

    @Override
    public long getTicksPerAmbientSpawns() {
        return getTicksPerSpawns(org.bukkit.entity.SpawnCategory.AMBIENT);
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

    // --- Sounds (ADR-056) ---------------------------------------------------------------------

    /** As Paper: off the server thread it throws; a {@code null} argument plays nothing. */
    private void sound(
            Location location,
            String key,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        AsyncGuard.catchOp(server, "play sound");
        if (location == null || key == null || category == null) {
            return;
        }
        // The coordinates are read in this world, whatever the location names.
        bridge.playSound(
                new LocationRecord(
                        bridge.key(), location.getX(), location.getY(), location.getZ(), 0, 0),
                key,
                category.name(),
                volume,
                pitch,
                seed);
    }

    private void sound(
            org.bukkit.entity.Entity emitter,
            String key,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        AsyncGuard.catchOp(server, "play sound");
        if (emitter instanceof ErisEntity entity && key != null && category != null) {
            bridge.playSound(entity.entityBridge(), key, category.name(), volume, pitch, seed);
        }
    }

    @SuppressWarnings("deprecation") // Sound#getKey
    private static String soundKey(org.bukkit.Sound sound) {
        return sound == null ? null : sound.getKey().asString();
    }

    @Override
    public void playSound(Location location, org.bukkit.Sound sound, float volume, float pitch) {
        playSound(location, sound, org.bukkit.SoundCategory.MASTER, volume, pitch);
    }

    @Override
    public void playSound(
            Location location,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {
        playSound(location, sound, category, volume, pitch, Presentation.randomSeed());
    }

    @Override
    public void playSound(
            Location location,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        sound(location, soundKey(sound), category, volume, pitch, seed);
    }

    @Override
    public void playSound(Location location, String sound, float volume, float pitch) {
        playSound(location, sound, org.bukkit.SoundCategory.MASTER, volume, pitch);
    }

    @Override
    public void playSound(
            Location location,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {
        playSound(location, sound, category, volume, pitch, Presentation.randomSeed());
    }

    @Override
    public void playSound(
            Location location,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        sound(location, sound, category, volume, pitch, seed);
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity, org.bukkit.Sound sound, float volume, float pitch) {
        playSound(entity, sound, org.bukkit.SoundCategory.MASTER, volume, pitch);
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {
        playSound(entity, sound, category, volume, pitch, Presentation.randomSeed());
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity,
            org.bukkit.Sound sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        sound(entity, soundKey(sound), category, volume, pitch, seed);
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity, String sound, float volume, float pitch) {
        playSound(entity, sound, org.bukkit.SoundCategory.MASTER, volume, pitch);
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch) {
        playSound(entity, sound, category, volume, pitch, Presentation.randomSeed());
    }

    @Override
    public void playSound(
            org.bukkit.entity.Entity entity,
            String sound,
            org.bukkit.SoundCategory category,
            float volume,
            float pitch,
            long seed) {
        sound(entity, sound, category, volume, pitch, seed);
    }
}
