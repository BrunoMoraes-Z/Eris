// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.ChunkCoord;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.TeleportRequest;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldDirectory;
import dev.brms.eris.bridge.WorldEnvironment;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The fake game's worlds, chunks and entities: enough state to exercise the Paper binding without
 * booting Minecraft. Mutators require the fake's main thread like the platform does, so the
 * binding's thread rules are observable.
 */
final class FakeWorlds implements WorldDirectory {

    final FakeBridge game;
    final List<FakeWorld> worlds = new CopyOnWriteArrayList<>();

    FakeWorlds(FakeBridge game) {
        this.game = game;
        add("minecraft:overworld", "world", WorldEnvironment.NORMAL);
        add("minecraft:the_nether", "world_nether", WorldEnvironment.NETHER);
        add(
                "twilightforest:twilight_forest",
                "twilightforest_twilight_forest",
                WorldEnvironment.CUSTOM);
    }

    FakeWorld add(String key, String name, WorldEnvironment environment) {
        FakeWorld world = new FakeWorld(game, key, name, environment);
        worlds.add(world);
        return world;
    }

    /** Replaces a world by a new bridge object with the same key, as unload and reload do. */
    FakeWorld reload(String key) {
        FakeWorld old = world(key);
        old.loaded = false;
        FakeWorld fresh = new FakeWorld(game, key, old.name, old.environment);
        worlds.set(worlds.indexOf(old), fresh);
        return fresh;
    }

    FakeWorld world(String key) {
        return worlds.stream().filter(w -> w.key.equals(key)).findFirst().orElseThrow();
    }

    @Override
    public List<WorldBridge> list() {
        return worlds.stream().filter(w -> w.loaded).map(w -> (WorldBridge) w).toList();
    }

    @Override
    public Optional<WorldBridge> byKey(String key) {
        return list().stream().filter(w -> w.key().equals(key)).findFirst();
    }

    @Override
    public Optional<WorldBridge> byName(String name) {
        return list().stream().filter(w -> w.name().equalsIgnoreCase(name)).findFirst();
    }

    @Override
    public Optional<WorldBridge> byUuid(UUID uuid) {
        return list().stream().filter(w -> w.uuid().equals(uuid)).findFirst();
    }

    @Override
    public WorldBridge defaultWorld() {
        return worlds.get(0);
    }

    static final class FakeWorld implements WorldBridge {
        final FakeBridge game;
        final String key;
        final String name;
        final UUID uuid;
        final WorldEnvironment environment;
        volatile boolean loaded = true;

        /** Completes asynchronous chunk loads on another thread, as a mod's executor might. */
        volatile boolean completeOffThread;

        volatile LocationRecord spawn;
        volatile long age = 123456;
        volatile boolean raining;
        volatile boolean thundering;
        final Map<String, String> rules =
                new HashMap<>(Map.of("doDaylightCycle", "true", "randomTickSpeed", "3"));
        final List<FakeEntity> entities = new CopyOnWriteArrayList<>();
        final Map<ChunkCoord, FakeChunk> chunks = new HashMap<>();

        FakeWorld(FakeBridge game, String key, String name, WorldEnvironment environment) {
            this.game = game;
            this.key = key;
            this.name = name;
            this.uuid = UUID.nameUUIDFromBytes(("world:" + key).getBytes());
            this.environment = environment;
            this.spawn = new LocationRecord(key, 0.5, 64, 0.5, 90f, 0f);
        }

        @Override
        public String key() {
            return key;
        }

        @Override
        public String name() {
            return name;
        }

        @Override
        public UUID uuid() {
            return uuid;
        }

        @Override
        public WorldEnvironment environment() {
            return environment;
        }

        @Override
        public long seed() {
            return 4242L;
        }

        @Override
        public int minHeight() {
            return -64;
        }

        @Override
        public int maxHeight() {
            return 320;
        }

        @Override
        public boolean isLoaded() {
            return loaded;
        }

        @Override
        public LocationRecord spawn() {
            return spawn;
        }

        @Override
        public boolean setSpawn(LocationRecord spawn) {
            game.requireMain("world spawn");
            this.spawn = spawn;
            return true;
        }

        @Override
        public long fullTime() {
            return age;
        }

        @Override
        public long dayTime() {
            return Math.floorMod(total, 24000L);
        }

        @Override
        public void setDayTime(long ticks) {
            game.requireMain("world time");
            this.total += Math.floorMod(ticks - total, 24000L);
        }

        /** The unbounded day time; {@link #dayTime} is derived like the platform does. */
        volatile long total = 5 * 24000 + 1000;

        @Override
        public long dayTimeTotal() {
            return total;
        }

        @Override
        public void dayTimeTotal(long ticks) {
            game.requireMain("world time");
            this.total = ticks;
        }

        @Override
        public boolean isRaining() {
            return raining;
        }

        @Override
        public boolean isThundering() {
            return thundering;
        }

        @Override
        public void setRaining(boolean raining) {
            game.requireMain("world weather");
            this.raining = raining;
        }

        @Override
        public void setThundering(boolean thundering) {
            game.requireMain("world weather");
            this.thundering = thundering;
        }

        @Override
        public Optional<String> gameRule(String rule) {
            return Optional.ofNullable(rules.get(rule));
        }

        @Override
        public List<PlayerBridge> players() {
            return entities.stream()
                    .filter(e -> e instanceof PlayerBridge)
                    .map(e -> (PlayerBridge) e)
                    .toList();
        }

        @Override
        public List<EntityBridge> entities() {
            return List.copyOf(entities);
        }

        @Override
        public Optional<EntityBridge> entity(UUID uuid) {
            return entities.stream()
                    .filter(e -> e.uuid().equals(uuid))
                    .map(e -> (EntityBridge) e)
                    .findFirst();
        }

        @Override
        public boolean isChunkLoaded(int chunkX, int chunkZ) {
            return chunks.containsKey(new ChunkCoord(chunkX, chunkZ));
        }

        @Override
        public List<ChunkBridge> loadedChunks() {
            return List.copyOf(chunks.values());
        }

        @Override
        public Optional<ChunkBridge> chunk(int chunkX, int chunkZ, boolean generate) {
            game.requireMain("chunk load");
            ChunkCoord coord = new ChunkCoord(chunkX, chunkZ);
            FakeChunk existing = chunks.get(coord);
            if (existing == null && generate) {
                existing = new FakeChunk(this, coord);
                chunks.put(coord, existing);
            }
            return Optional.ofNullable(existing);
        }

        /** Completes on the next tick, on the main thread, like the platform. */
        @Override
        public CompletableFuture<Optional<ChunkBridge>> chunkAsync(
                int chunkX, int chunkZ, boolean generate, boolean urgent) {
            CompletableFuture<Optional<ChunkBridge>> future = new CompletableFuture<>();
            game.later(() -> {
                Optional<ChunkBridge> loadedChunk = chunk(chunkX, chunkZ, generate);
                if (completeOffThread) {
                    new Thread(() -> future.complete(loadedChunk)).start();
                } else {
                    future.complete(loadedChunk);
                }
            });
            return future;
        }

        @Override
        public Object nativeHandle() {
            return null;
        }
    }

    static final class FakeChunk implements ChunkBridge {
        final FakeWorld world;
        final ChunkCoord coord;

        FakeChunk(FakeWorld world, ChunkCoord coord) {
            this.world = world;
            this.coord = coord;
        }

        @Override
        public String worldKey() {
            return world.key;
        }

        @Override
        public ChunkCoord coord() {
            return coord;
        }

        @Override
        public boolean isLoaded() {
            return world.chunks.get(coord) == this;
        }

        @Override
        public List<EntityBridge> entities() {
            List<EntityBridge> inside = new ArrayList<>();
            for (FakeEntity entity : world.entities) {
                if (entity.location().chunk().equals(coord)) {
                    inside.add(entity);
                }
            }
            return inside;
        }

        @Override
        public Object nativeHandle() {
            return null;
        }
    }

    /** A non-living entity of the fake game. */
    static class FakeEntity implements EntityBridge {
        FakeBridge game;
        final UUID uuid;
        final String type;
        final int id;
        volatile LocationRecord location;
        volatile Vec3d velocity = Vec3d.ZERO;
        volatile boolean alive = true;
        volatile String customName;
        volatile FakeEntity vehicle;
        final List<FakeEntity> passengers = new CopyOnWriteArrayList<>();

        /** Every teleport the binding asked for, in order. */
        final List<TeleportRequest> teleports = new CopyOnWriteArrayList<>();

        private static int nextId = 100;

        FakeEntity(String type, UUID uuid, LocationRecord location) {
            this.type = type;
            this.uuid = uuid;
            this.location = location;
            this.id = nextId++;
        }

        FakeEntity(FakeBridge game, String type, LocationRecord location) {
            this(type, UUID.randomUUID(), location);
            this.game = game;
            game.worlds.world(location.worldKey()).entities.add(this);
        }

        @Override
        public UUID uuid() {
            return uuid;
        }

        @Override
        public int entityId() {
            return id;
        }

        @Override
        public String typeKey() {
            return type;
        }

        @Override
        public LocationRecord location() {
            return location;
        }

        @Override
        public Vec3d velocity() {
            return velocity;
        }

        @Override
        public void setVelocity(Vec3d velocity) {
            game.requireMain("entity velocity");
            this.velocity = velocity;
        }

        @Override
        public String worldKey() {
            return location.worldKey();
        }

        @Override
        public Optional<WorldBridge> world() {
            return game.worlds.byKey(location.worldKey());
        }

        @Override
        public boolean isAlive() {
            return alive;
        }

        @Override
        public Optional<String> customName() {
            return Optional.ofNullable(customName);
        }

        @Override
        public void setCustomName(String legacyText) {
            game.requireMain("entity custom name");
            this.customName = legacyText;
        }

        @Override
        public void remove() {
            game.requireMain("entity remove");
            alive = false;
            game.worlds.world(location.worldKey()).entities.remove(this);
        }

        @Override
        public List<EntityBridge> passengers() {
            return List.copyOf(passengers);
        }

        @Override
        public Optional<EntityBridge> vehicle() {
            return Optional.ofNullable(vehicle);
        }

        @Override
        public boolean teleport(TeleportRequest request) {
            game.requireMain("teleport");
            teleports.add(request);
            if (!alive) {
                return false;
            }
            game.worlds.world(location.worldKey()).entities.remove(this);
            location = request.to();
            game.worlds.world(location.worldKey()).entities.add(this);
            return true;
        }

        @Override
        public CompletableFuture<Boolean> teleportAsync(TeleportRequest request) {
            throw new UnsupportedOperationException(
                    "the binding loads the chunk itself so that the events fire after it");
        }

        @Override
        public Object nativeHandle() {
            return null;
        }

        @Override
        public String toString() {
            return type + "@" + uuid.toString().toLowerCase(Locale.ROOT).substring(0, 8);
        }
    }

    /** A living entity of the fake game. */
    static class FakeLiving extends FakeEntity implements LivingEntityBridge {
        volatile double health = 20;
        volatile double maxHealth = 20;

        FakeLiving(FakeBridge game, String type, LocationRecord location) {
            super(game, type, location);
        }

        FakeLiving(String type, UUID uuid, LocationRecord location) {
            super(type, uuid, location);
        }

        @Override
        public double health() {
            return health;
        }

        @Override
        public double maxHealth() {
            return maxHealth;
        }

        @Override
        public void setHealth(double health) {
            game.requireMain("entity health");
            this.health = health;
        }
    }
}
