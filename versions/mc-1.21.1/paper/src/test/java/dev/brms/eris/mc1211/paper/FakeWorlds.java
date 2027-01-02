// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.ChunkCapture;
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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The fake game's worlds, chunks and entities: enough state to exercise the Paper binding without
 * booting Minecraft. Mutators require the fake's main thread like the platform does, so the
 * binding's thread rules are observable.
 */
final class FakeWorlds implements WorldDirectory {

    final FakeBridge game;
    final List<FakeWorld> worlds = new CopyOnWriteArrayList<>();

    /** Every ride and dismount the binding asked for, in order. */
    final List<String> rides = new CopyOnWriteArrayList<>();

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
        // Allocation like the platform's map lookup, so allocation tests measure the binding.
        for (FakeWorld world : worlds) {
            if (world.loaded && world.key.equals(key)) {
                return Optional.of(world);
            }
        }
        return Optional.empty();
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
        // ADR-072: kept as the platform keeps them.
        volatile byte[] worldData = new byte[0];

        @Override
        public byte[] persistentData() {
            return worldData;
        }

        @Override
        public void setPersistentData(byte[] value) {
            worldData = value;
        }

        volatile int clearWeatherTime = 0;

        @Override
        public int clearWeatherTime() {
            return clearWeatherTime;
        }

        @Override
        public void setClearWeatherTime(int value) {
            clearWeatherTime = value;
        }

        volatile dev.brms.eris.bridge.WorldCounts counts = dev.brms.eris.bridge.WorldCounts.NONE;

        @Override
        public dev.brms.eris.bridge.WorldCounts counts() {
            return counts;
        }

        final Map<String, Integer> spawnLimits = new ConcurrentHashMap<>();
        final Map<String, Integer> spawnIntervals = new ConcurrentHashMap<>();

        @Override
        public int spawnLimit(String category) {
            return spawnLimits.getOrDefault(category, -1);
        }

        @Override
        public void setSpawnLimit(String category, int limit) {
            spawnLimits.put(category, limit);
        }

        @Override
        public int spawnInterval(String category) {
            return spawnIntervals.getOrDefault(category, -1);
        }

        @Override
        public void setSpawnInterval(String category, int ticks) {
            spawnIntervals.put(category, ticks);
        }

        /** The world sounds of ADR-056: what was played, where or from whom, and the seed. */
        final List<String> sounds = new CopyOnWriteArrayList<>();

        @Override
        public void playSound(
                LocationRecord at,
                String soundKey,
                String category,
                float volume,
                float pitch,
                long seed) {
            sounds.add(
                    at.worldKey()
                            + " "
                            + at.x()
                            + ","
                            + at.y()
                            + ","
                            + at.z()
                            + " "
                            + soundKey
                            + "|"
                            + category
                            + "|"
                            + volume
                            + "|"
                            + pitch
                            + "|"
                            + seed);
        }

        @Override
        public void playSound(
                dev.brms.eris.bridge.EntityBridge emitter,
                String soundKey,
                String category,
                float volume,
                float pitch,
                long seed) {
            sounds.add(
                    emitter.uuid()
                            + " "
                            + soundKey
                            + "|"
                            + category
                            + "|"
                            + volume
                            + "|"
                            + pitch
                            + "|"
                            + seed);
        }

        @Override
        public void playLevelEvent(LocationRecord at, int eventId, int data, int radius) {
            levelEvents.add(new FakeBridge.FakePlayer.LevelEvent(at, eventId, data, radius));
        }

        final List<FakeBridge.FakePlayer.LevelEvent> levelEvents =
                new java.util.concurrent.CopyOnWriteArrayList<>();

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

        // Blocks (ADR-022): a sparse map of states over an all-air world with a stone floor at Y
        // 62.
        final Map<String, String> blocks = new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.Set<String> blockEntities =
                java.util.concurrent.ConcurrentHashMap.newKeySet();
        final List<String> blockWrites = new CopyOnWriteArrayList<>();

        /** The plugin data of block entities by position, as binary NBT (ADR-019 Amendment A). */
        final Map<String, byte[]> blockData = new java.util.concurrent.ConcurrentHashMap<>();

        final List<String> explosions = new CopyOnWriteArrayList<>();
        volatile int rainTime;
        volatile int thunderTime;
        final FakeBorder border = new FakeBorder();

        // ADR-066, track W.
        final List<String> rays = new CopyOnWriteArrayList<>();
        final List<String> collisionChecks = new CopyOnWriteArrayList<>();
        final List<SentParticles> particles = new CopyOnWriteArrayList<>();
        final java.util.Set<ChunkCoord> forced = java.util.concurrent.ConcurrentHashMap.newKeySet();
        final List<String> features = new CopyOnWriteArrayList<>();
        final List<String> spawnFlagWrites = new CopyOnWriteArrayList<>();
        volatile dev.brms.eris.bridge.BlockHit rayHit;
        volatile dev.brms.eris.bridge.DimensionTraits traits =
                new dev.brms.eris.bridge.DimensionTraits(
                        true, true, false, false, false, false, true, false);

        record SentParticles(
                dev.brms.eris.bridge.ParticleBurst burst,
                List<PlayerBridge> receivers,
                PlayerBridge source) {}

        @Override
        public Optional<dev.brms.eris.bridge.BlockHit> rayTraceBlocks(
                Vec3d from,
                Vec3d to,
                dev.brms.eris.bridge.RayFluids fluids,
                boolean collidersOnly,
                java.util.function.Predicate<dev.brms.eris.bridge.BlockCoord> filter) {
            game.requireMain("ray trace");
            rays.add(from + " " + to + " " + fluids + " " + collidersOnly);
            dev.brms.eris.bridge.BlockHit hit = rayHit;
            return hit == null || (filter != null && !filter.test(hit.block()))
                    ? Optional.empty()
                    : Optional.of(hit);
        }

        @Override
        public boolean hasCollisions(dev.brms.eris.bridge.Box3d box) {
            game.requireMain("collision check");
            collisionChecks.add(box.min() + " " + box.max());
            return true;
        }

        @Override
        public void spawnParticles(
                dev.brms.eris.bridge.ParticleBurst burst,
                List<PlayerBridge> receivers,
                PlayerBridge source) {
            game.requireMain("particle spawn");
            particles.add(new SentParticles(burst, receivers, source));
        }

        @Override
        public List<ChunkCoord> forcedChunks() {
            game.requireMain("forced chunk read");
            return List.copyOf(forced);
        }

        @Override
        public boolean setChunkForced(int chunkX, int chunkZ, boolean value) {
            game.requireMain("forced chunk change");
            ChunkCoord coord = new ChunkCoord(chunkX, chunkZ);
            return value ? forced.add(coord) : forced.remove(coord);
        }

        // ADR-066 Amendment A.
        final Map<ChunkCoord, java.util.Set<String>> tickets =
                new java.util.concurrent.ConcurrentHashMap<>();

        @Override
        public boolean addPluginTicket(int chunkX, int chunkZ, String owner) {
            game.requireMain("plugin chunk ticket");
            return tickets.computeIfAbsent(
                            new ChunkCoord(chunkX, chunkZ),
                            c -> java.util.concurrent.ConcurrentHashMap.newKeySet())
                    .add(owner);
        }

        @Override
        public boolean removePluginTicket(int chunkX, int chunkZ, String owner) {
            game.requireMain("plugin chunk ticket");
            java.util.Set<String> owners = tickets.get(new ChunkCoord(chunkX, chunkZ));
            boolean removed = owners != null && owners.remove(owner);
            tickets.values().removeIf(java.util.Set::isEmpty);
            return removed;
        }

        @Override
        public void removePluginTickets(String owner) {
            if (!tickets.isEmpty()) {
                game.requireMain("plugin chunk ticket release");
                tickets.values().forEach(owners -> owners.remove(owner));
                tickets.values().removeIf(java.util.Set::isEmpty);
            }
        }

        @Override
        public List<String> pluginTicketOwners(int chunkX, int chunkZ) {
            return List.copyOf(
                    tickets.getOrDefault(new ChunkCoord(chunkX, chunkZ), java.util.Set.of()));
        }

        @Override
        public Map<String, List<ChunkCoord>> pluginTickets() {
            Map<String, List<ChunkCoord>> byOwner = new java.util.HashMap<>();
            tickets.forEach((chunk, owners) ->
                    owners.forEach(owner ->
                            byOwner.computeIfAbsent(owner, o -> new java.util.ArrayList<>())
                                    .add(chunk)));
            return byOwner;
        }

        @Override
        public dev.brms.eris.bridge.DimensionTraits dimensionTraits() {
            return traits;
        }

        @Override
        public boolean isDay() {
            return true;
        }

        @Override
        public boolean isHardcore() {
            return false;
        }

        @Override
        public boolean spawnsMonsters() {
            return false;
        }

        @Override
        public boolean spawnsAnimals() {
            return true;
        }

        @Override
        public void setSpawnFlags(boolean monsters, boolean animals) {
            game.requireMain("spawn flag change");
            spawnFlagWrites.add(monsters + "," + animals);
        }

        @Override
        public boolean placeFeature(
                int x, int y, int z, String key, java.util.random.RandomGenerator random) {
            game.requireMain("feature placement");
            features.add(at(x, y, z) + "=" + key);
            return true;
        }

        static String at(int x, int y, int z) {
            return x + "," + y + "," + z;
        }

        // ADR-055
        volatile java.nio.file.Path folder = java.nio.file.Path.of("world").toAbsolutePath();
        final List<String> biomeWrites = new CopyOnWriteArrayList<>();
        final List<String> refreshed = new CopyOnWriteArrayList<>();
        final List<String> ruleWrites = new CopyOnWriteArrayList<>();

        /** The signal given at "x,y,z" towards a side, as "x,y,z/SIDE". */
        final Map<String, Integer> signals = new java.util.concurrent.ConcurrentHashMap<>();

        final Map<String, Integer> directSignals = new java.util.concurrent.ConcurrentHashMap<>();
        final java.util.Set<String> neighbourSignals =
                java.util.concurrent.ConcurrentHashMap.newKeySet();

        @Override
        public java.nio.file.Path folder() {
            return folder;
        }

        @Override
        public boolean setBiome(int x, int y, int z, String biomeKey) {
            game.requireMain("biome change");
            biomeWrites.add(at(x, y, z) + "=" + biomeKey);
            biomes.put(at(x, y, z), biomeKey);
            return true;
        }

        @Override
        public boolean refreshChunk(int chunkX, int chunkZ) {
            game.requireMain("chunk refresh");
            refreshed.add(chunkX + "," + chunkZ);
            return chunkX == 0;
        }

        @Override
        public boolean setGameRule(String name, String value) {
            game.requireMain("game rule change");
            if (!rules.containsKey(name)) {
                return false;
            }
            // As the platform: the hook first, then the value it ends with (ADR-070).
            if (game.gameRule.hasSubscribers()) {
                var change =
                        new dev.brms.eris.bridge.GameRuleChange(
                                this, java.util.Optional.empty(), name, value);
                game.gameRule.fire(change);
                if (change.cancelled()) {
                    return false;
                }
                value = change.value();
            }
            ruleWrites.add(name + "=" + value);
            rules.put(name, value);
            return true;
        }

        @Override
        public int signal(int x, int y, int z, dev.brms.eris.bridge.BlockSide side) {
            game.requireMain("redstone read");
            return signals.getOrDefault(at(x, y, z) + "/" + side, 0);
        }

        @Override
        public int directSignalTo(int x, int y, int z) {
            game.requireMain("redstone read");
            return directSignals.getOrDefault(at(x, y, z), 0);
        }

        @Override
        public boolean hasNeighborSignal(int x, int y, int z) {
            game.requireMain("redstone read");
            return neighbourSignals.contains(at(x, y, z));
        }

        @Override
        public int seaLevel() {
            return 63;
        }

        @Override
        public int logicalHeight() {
            return 384;
        }

        @Override
        public String blockState(int x, int y, int z) {
            String state = blocks.get(at(x, y, z));
            if (state != null) {
                return state;
            }
            return y <= 62 && y >= -64 ? "minecraft:stone" : "minecraft:air";
        }

        @Override
        public int light(int x, int y, int z, dev.brms.eris.bridge.LightKind kind) {
            return kind == dev.brms.eris.bridge.LightKind.SKY ? 15 : 0;
        }

        /** The typed block entity data by position, and container block inventories. */
        final Map<String, byte[]> entityData = new java.util.concurrent.ConcurrentHashMap<>();

        /** The writes of typed data, as {@code position,type}. */
        final List<String> entityWrites = new CopyOnWriteArrayList<>();

        final Map<String, dev.brms.eris.bridge.InventoryBridge> containers =
                new java.util.concurrent.ConcurrentHashMap<>();

        /** The stored tags of a position, never null. */
        Map<String, Object> entityTags(String key) {
            byte[] bytes = entityData.get(key);
            try {
                return bytes == null ? new java.util.LinkedHashMap<>() : NbtBytes.read(bytes);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }

        void putEntityTags(String key, Map<String, Object> tags) {
            try {
                entityData.put(key, NbtBytes.write(tags));
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }

        @Override
        public Optional<byte[]> blockEntityData(int x, int y, int z) {
            game.requireMain("block entity data");
            String key = at(x, y, z);
            if (!entityData.containsKey(key) && !blockEntities.contains(key)) {
                return Optional.empty();
            }
            Map<String, Object> tags = entityTags(key);
            try {
                return Optional.of(NbtBytes.write(tags));
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }

        @Override
        public boolean setBlockEntityData(int x, int y, int z, String type, byte[] nbt) {
            game.requireMain("block entity data");
            String key = at(x, y, z);
            if (!entityData.containsKey(key) && !blockEntities.contains(key)) {
                return false;
            }
            Map<String, Object> tags = entityTags(key);
            try {
                tags.putAll(NbtBytes.read(nbt));
                tags.remove("profile", "");
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
            putEntityTags(key, tags);
            entityWrites.add(key + "," + type);
            return true;
        }

        @Override
        public Optional<dev.brms.eris.bridge.InventoryBridge> blockInventory(
                int x, int y, int z, boolean combined) {
            game.requireMain("block inventory");
            return Optional.ofNullable(containers.get(at(x, y, z)));
        }

        /** The break calls of the fake, as {@code x,y,z,tool,effect,experience}. */
        final List<String> breaks = new CopyOnWriteArrayList<>();

        @Override
        public boolean breakNaturally(
                int x,
                int y,
                int z,
                dev.brms.eris.bridge.ItemSnapshot tool,
                boolean triggerEffect,
                boolean dropExperience) {
            game.requireMain("block break");
            breaks.add(
                    at(x, y, z)
                            + ","
                            + (tool == null ? "none" : tool.typeKey())
                            + ","
                            + triggerEffect
                            + ","
                            + dropExperience);
            String state = blockState(x, y, z);
            if (state.equals("minecraft:air")) {
                return false;
            }
            blocks.put(at(x, y, z), "minecraft:air");
            blockEntities.remove(at(x, y, z));
            blockData.remove(at(x, y, z));
            entityData.remove(at(x, y, z));
            return true;
        }

        @Override
        public boolean hasBlockEntity(int x, int y, int z) {
            return blockEntities.contains(at(x, y, z));
        }

        @Override
        public Optional<byte[]> blockPersistentData(int x, int y, int z) {
            String key = at(x, y, z);
            return blockEntities.contains(key)
                    ? Optional.of(blockData.getOrDefault(key, new byte[0]).clone())
                    : Optional.empty();
        }

        @Override
        public boolean setBlockPersistentData(int x, int y, int z, byte[] nbt) {
            game.requireMain("block entity persistent data");
            if (nbt == null) {
                throw new IllegalArgumentException("Block entity persistent data is null");
            }
            String key = at(x, y, z);
            if (!blockEntities.contains(key)) {
                return false;
            }
            if (nbt.length == 0) {
                blockData.remove(key);
            } else {
                blockData.put(key, nbt.clone());
            }
            return true;
        }

        // ADR-022 Amendment E: pending loot and stored biomes by position.
        final Map<String, BlockLoot> loot = new java.util.concurrent.ConcurrentHashMap<>();

        /** The positions whose loot was asked for, in order. */
        final List<String> lootReads = new CopyOnWriteArrayList<>();

        final Map<String, String> biomes = new java.util.concurrent.ConcurrentHashMap<>();

        /** The flags of every chunk capture, as {@code heightMap,biomes,light}. */
        final List<String> captures = new CopyOnWriteArrayList<>();

        @Override
        public Optional<BlockLoot> blockLoot(int x, int y, int z) {
            lootReads.add(at(x, y, z));
            return Optional.ofNullable(loot.get(at(x, y, z)));
        }

        /** The positions of containers that hold items. */
        final java.util.Set<String> filled = java.util.concurrent.ConcurrentHashMap.newKeySet();

        @Override
        public boolean setBlockLoot(int x, int y, int z, BlockLoot value) {
            game.requireMain("block loot");
            String key = at(x, y, z);
            BlockLoot old = loot.get(key);
            if (old == null
                    || value.table() != null && old.table() == null && filled.contains(key)) {
                return false;
            }
            loot.put(key, value);
            return true;
        }

        @Override
        public String biome(int x, int y, int z) {
            return biomes.getOrDefault(at(x, y, z), "minecraft:plains");
        }

        @Override
        public boolean setBlockState(int x, int y, int z, String state, boolean physics) {
            game.requireMain("block change");
            if (y < -64 || y >= 320) {
                return false;
            }
            var parsed = game.blocks.parseState(state);
            if (parsed.isEmpty()) {
                return false;
            }
            String old = blockState(x, y, z);
            String key = at(x, y, z);
            var info = game.blocks.type(parsed.get().replaceAll("\\[.*", "")).orElseThrow();
            if (blockEntities.contains(key)
                    && !old.replaceAll("\\[.*", "").equals(parsed.get().replaceAll("\\[.*", ""))) {
                blockEntities.remove(key);
                blockData.remove(key);
            }
            if (info.hasBlockEntity()) {
                blockEntities.add(key);
            }
            blocks.put(key, parsed.get());
            blockWrites.add(key + "=" + parsed.get() + (physics ? "+physics" : ""));
            return true;
        }

        @Override
        public int highestBlockY(int x, int z, String heightMap) {
            for (int y = 319; y >= -64; y--) {
                String state = blockState(x, y, z);
                if (!state.startsWith("minecraft:air")) {
                    return y;
                }
            }
            return -65;
        }

        @Override
        public boolean isChunkGenerated(int chunkX, int chunkZ) {
            return chunks.containsKey(new ChunkCoord(chunkX, chunkZ));
        }

        @Override
        public dev.brms.eris.bridge.WorldBorderBridge border() {
            return border;
        }

        @Override
        public void setRainTime(int ticks) {
            rainTime = ticks;
        }

        @Override
        public void setThunderTime(int ticks) {
            thunderTime = ticks;
        }

        @Override
        public int rainTime() {
            return rainTime;
        }

        @Override
        public int thunderTime() {
            return thunderTime;
        }

        /** The boxes asked for, as the bridge got them. */
        final List<Vec3d[]> searches = new CopyOnWriteArrayList<>();

        /** The fake's entities are points: a box holds those whose position is inside. */
        @Override
        public List<EntityBridge> entitiesIntersecting(Vec3d min, Vec3d max) {
            game.requireMain("entity search");
            searches.add(new Vec3d[] {min, max});
            return entities.stream()
                    .filter(e -> e.location().x() >= min.x() && e.location().x() <= max.x())
                    .filter(e -> e.location().y() >= min.y() && e.location().y() <= max.y())
                    .filter(e -> e.location().z() >= min.z() && e.location().z() <= max.z())
                    .map(e -> (EntityBridge) e)
                    .toList();
        }

        /** A cart is no living entity; anything else the fake creates is one. */
        private static FakeEntity newEntity(String typeKey, LocationRecord at) {
            return typeKey.endsWith("minecart")
                    ? new FakeEntity(typeKey, UUID.randomUUID(), at)
                    : new FakeLiving(typeKey, UUID.randomUUID(), at);
        }

        @Override
        public Optional<EntityBridge> spawnEntity(LocationRecord at, String entityTypeKey) {
            game.requireMain("entity spawn");
            if (!game.creates(entityTypeKey)) {
                return Optional.empty();
            }
            FakeEntity spawned = newEntity(entityTypeKey, at);
            spawned.game = game;
            // The game fires the spawn hook inside the call; a cancel leaves the entity out of the
            // world but still handed back, as McWorld does.
            dev.brms.eris.bridge.EntitySpawn spawn =
                    new dev.brms.eris.bridge.EntitySpawn(spawned, false);
            game.entitySpawn.fire(spawn);
            if (!spawn.cancelled()) {
                entities.add(spawned);
            }
            return Optional.of(spawned);
        }

        /** A mod's veto too late for the spawn hook: the entity is not added. */
        volatile boolean refusesAdds;

        /** The created entities, as {@code type finalizeSpawn}. */
        final List<String> created = new CopyOnWriteArrayList<>();

        @Override
        public Optional<EntityBridge> createEntity(
                LocationRecord at, String entityTypeKey, boolean finalizeSpawn) {
            game.requireMain("entity create");
            if (!game.creates(entityTypeKey)) {
                return Optional.empty();
            }
            FakeEntity entity = newEntity(entityTypeKey, at);
            entity.game = game;
            created.add(entityTypeKey + " " + finalizeSpawn);
            return Optional.of(entity);
        }

        @Override
        public boolean addEntity(EntityBridge bridge) {
            game.requireMain("entity add");
            FakeEntity entity = (FakeEntity) bridge;
            if (entities.contains(entity) || !entity.worldKey().equals(key)) {
                throw new IllegalArgumentException("Entity is in a world or of another one");
            }
            if (!entity.alive) {
                return false;
            }
            dev.brms.eris.bridge.EntitySpawn spawn =
                    new dev.brms.eris.bridge.EntitySpawn(entity, false);
            game.entitySpawn.fire(spawn);
            if (!spawn.cancelled() && !refusesAdds) {
                entities.add(entity);
                // Riders that are in no world yet are added with it, as the contract says.
                entity.passengers.stream()
                        .filter(rider -> !entities.contains(rider))
                        .forEach(this::addEntity);
            }
            return entities.contains(entity);
        }

        @Override
        public Optional<EntityBridge> strikeLightning(LocationRecord at, boolean effectOnly) {
            game.requireMain("lightning strike");
            FakeBolt bolt = new FakeBolt(game, at, effectOnly);
            dev.brms.eris.bridge.LightningStrike strike =
                    new dev.brms.eris.bridge.LightningStrike(
                            bolt, dev.brms.eris.bridge.LightningStrike.Cause.CUSTOM, false);
            game.lightning.fire(strike);
            if (!strike.cancelled()) {
                entities.add(bolt);
            }
            return Optional.of(bolt);
        }

        @Override
        public boolean explode(
                LocationRecord at,
                float power,
                boolean fire,
                boolean breakBlocks,
                EntityBridge source) {
            game.requireMain("explosion");
            explosions.add(power + "," + fire + "," + breakBlocks + "," + (source != null));
            return true;
        }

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
            if (!key.equals("minecraft:overworld")) {
                return false;
            }
            this.spawn = spawn;
            return true;
        }

        volatile Difficulty difficulty = Difficulty.EASY;
        volatile Boolean pvp;
        final Map<String, String> ruleDefaults =
                new HashMap<>(Map.of("spawnChunkRadius", "2", "doDaylightCycle", "true"));
        volatile double coordinateScale = 1.0;
        volatile boolean skyLight = true;
        volatile boolean flat;
        volatile boolean structures = true;

        @Override
        public Difficulty difficulty() {
            return difficulty;
        }

        @Override
        public boolean setDifficulty(Difficulty wanted) {
            game.requireMain("difficulty change");
            if (wanted == difficulty) {
                return true;
            }
            if (!key.equals("minecraft:overworld")) {
                return false;
            }
            difficulty = wanted;
            return true;
        }

        @Override
        public boolean pvpAllowed() {
            return pvp == null ? game.serverInfo().pvpAllowed() : pvp;
        }

        @Override
        public void setPvpAllowed(boolean allowed) {
            game.requireMain("world PvP change");
            pvp = allowed;
        }

        @Override
        public java.util.Optional<String> gameRuleDefault(String name) {
            return java.util.Optional.ofNullable(ruleDefaults.get(name));
        }

        @Override
        public double coordinateScale() {
            return coordinateScale;
        }

        @Override
        public boolean hasSkyLight() {
            return skyLight;
        }

        @Override
        public boolean isFlat() {
            return flat;
        }

        @Override
        public boolean generatesStructures() {
            return structures;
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

        volatile boolean abandonLoads;

        /** Completes on the next tick, on the main thread, like the platform. */
        @Override
        public CompletableFuture<Optional<ChunkBridge>> chunkAsync(
                int chunkX, int chunkZ, boolean generate, boolean urgent) {
            CompletableFuture<Optional<ChunkBridge>> future = new CompletableFuture<>();
            if (abandonLoads) {
                future.complete(Optional.empty()); // as a failed load
                return future;
            }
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
        // ADR-072: kept as the platform keeps them.
        volatile byte[] chunkData = new byte[0];

        @Override
        public byte[] persistentData() {
            return chunkData;
        }

        volatile long inhabitedTime = 0;

        @Override
        public long inhabitedTime() {
            return inhabitedTime;
        }

        @Override
        public void setInhabitedTime(long value) {
            inhabitedTime = value;
        }

        volatile String status = "ENTITY_TICKING";

        @Override
        public String status() {
            return status;
        }

        @Override
        public boolean setPersistentData(byte[] nbt) {
            chunkData = nbt;
            return true;
        }

        final FakeWorld world;
        final ChunkCoord coord;

        FakeChunk(FakeWorld world, ChunkCoord coord) {
            this.world = world;
            this.coord = coord;
        }

        /** A chunk that was never generated: the game answers no capture. */
        volatile boolean neverGenerated;

        @Override
        public Optional<ChunkCapture> capture(boolean heightMap, boolean biomes, boolean light) {
            world.captures.add(heightMap + "," + biomes + "," + light);
            return neverGenerated
                    ? Optional.empty()
                    : Optional.of(new FakeCapture(this, heightMap, biomes, light));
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
        public List<dev.brms.eris.bridge.BlockCoord> blockEntities() {
            List<dev.brms.eris.bridge.BlockCoord> inside = new ArrayList<>();
            for (String key : world.blockEntities) {
                String[] parts = key.split(",");
                int x = Integer.parseInt(parts[0]);
                int z = Integer.parseInt(parts[2]);
                if (x >> 4 == coord.x() && z >> 4 == coord.z()) {
                    inside.add(
                            new dev.brms.eris.bridge.BlockCoord(x, Integer.parseInt(parts[1]), z));
                }
            }
            return inside;
        }

        @Override
        public Object nativeHandle() {
            return null;
        }
    }

    /** The boat members over plain fields, with the platform's thread rule. */
    static final class FakeBoat implements dev.brms.eris.bridge.BoatBridge {
        private final FakeEntity entity;
        volatile String variant = "oak";
        volatile Status status = Status.IN_AIR;
        volatile String itemKey = "minecraft:oak_boat";

        FakeBoat(FakeEntity entity) {
            this.entity = entity;
        }

        @Override
        public String variant() {
            return variant;
        }

        @Override
        public void setVariant(String name) {
            entity.game.requireMain("boat variant");
            variant = name;
        }

        @Override
        public Status status() {
            entity.game.requireMain("boat status");
            return status;
        }

        @Override
        public String itemKey() {
            return itemKey;
        }
    }

    /** The minecart members over plain fields, with the platform's refusals and thread rule. */
    static final class FakeMinecart implements dev.brms.eris.bridge.MinecartBridge {
        private final FakeEntity entity;
        volatile double damage;
        volatile double maxSpeed = 0.4;
        volatile boolean slowWhenEmpty = true;
        volatile Vec3d flying = new Vec3d(0.95, 0.95, 0.95);
        volatile Vec3d derailed = new Vec3d(0.5, 0.5, 0.5);
        volatile String display = "minecraft:air";
        volatile boolean customDisplay;
        volatile int offset = 6;
        volatile String itemKey = "minecraft:minecart";

        FakeMinecart(FakeEntity entity) {
            this.entity = entity;
        }

        private void written() {
            entity.game.requireMain("minecart");
        }

        @Override
        public double damage() {
            return damage;
        }

        @Override
        public void setDamage(double value) {
            written();
            damage = value;
        }

        @Override
        public double maxSpeed() {
            return maxSpeed;
        }

        @Override
        public void setMaxSpeed(double speed) {
            written();
            if (speed >= 0 && speed < Double.POSITIVE_INFINITY) {
                maxSpeed = speed;
            }
        }

        @Override
        public boolean slowWhenEmpty() {
            return slowWhenEmpty;
        }

        @Override
        public void setSlowWhenEmpty(boolean slow) {
            written();
            slowWhenEmpty = slow;
        }

        @Override
        public Vec3d flyingVelocityMod() {
            return flying;
        }

        @Override
        public void setFlyingVelocityMod(Vec3d factor) {
            written();
            flying = factor;
        }

        @Override
        public Vec3d derailedVelocityMod() {
            return derailed;
        }

        @Override
        public void setDerailedVelocityMod(Vec3d factor) {
            written();
            derailed = factor;
        }

        @Override
        public String displayBlock() {
            return display;
        }

        @Override
        public void setDisplayBlock(String state) {
            written();
            display = state == null ? "minecraft:air" : state;
            customDisplay = state != null;
        }

        @Override
        public int displayOffset() {
            return offset;
        }

        @Override
        public void setDisplayOffset(int value) {
            written();
            offset = value;
            customDisplay = true;
        }

        @Override
        public String itemKey() {
            return itemKey;
        }
    }

    /** A non-living entity of the fake game. */
    static final class FakeBolt extends FakeEntity {
        boolean effect;
        dev.brms.eris.bridge.PlayerBridge causingPlayer;

        FakeBolt(FakeBridge game, LocationRecord at, boolean effect) {
            super(game, "minecraft:lightning_bolt", at);
            this.effect = effect;
        }

        @Override
        public Optional<dev.brms.eris.bridge.LightningInfo> lightning() {
            return Optional.of(
                    new dev.brms.eris.bridge.LightningInfo(
                            effect, Optional.ofNullable(causingPlayer)));
        }
    }

    /** A fishing bobber of the fake game. */
    static final class FakeBobber extends FakeEntity
            implements dev.brms.eris.bridge.FishingHookBridge {
        boolean openWater;
        EntityBridge hooked;

        FakeBobber(FakeBridge game, LocationRecord at) {
            super(game, "minecraft:fishing_bobber", at);
        }

        @Override
        public boolean inOpenWater() {
            return openWater;
        }

        @Override
        public Optional<EntityBridge> hookedEntity() {
            return Optional.ofNullable(hooked);
        }
    }

    static class FakeEntity implements EntityBridge {
        /** The views a test gave it (ADR-072 Amendment A). */
        final FakeViews views = new FakeViews();

        volatile Optional<String> paintingVariant = Optional.empty();

        @Override
        public Optional<String> paintingVariant() {
            return paintingVariant;
        }

        @Override
        public Optional<dev.brms.eris.bridge.ArrowBridge> arrow() {
            return views.view(dev.brms.eris.bridge.ArrowBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.TridentBridge> trident() {
            return views.view(dev.brms.eris.bridge.TridentBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.FallingBlockBridge> fallingBlock() {
            return views.view(dev.brms.eris.bridge.FallingBlockBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.DroppedItemBridge> droppedItem() {
            return views.view(dev.brms.eris.bridge.DroppedItemBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.FireworkBridge> firework() {
            return views.view(dev.brms.eris.bridge.FireworkBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.PrimedTntBridge> primedTnt() {
            return views.view(dev.brms.eris.bridge.PrimedTntBridge.class);
        }

        // ADR-072: kept as the platform keeps them.
        volatile boolean invisible = false;

        @Override
        public boolean isInvisible() {
            return invisible;
        }

        @Override
        public void setInvisible(boolean value) {
            invisible = value;
        }

        volatile boolean persistent = true;

        @Override
        public boolean isPersistent() {
            return persistent;
        }

        @Override
        public void setPersistent(boolean value) {
            persistent = value;
        }

        volatile boolean visibleByDefault = true;

        @Override
        public boolean isVisibleByDefault() {
            return visibleByDefault;
        }

        @Override
        public void setVisibleByDefault(boolean value) {
            visibleByDefault = value;
        }

        volatile boolean visualFire = false;

        @Override
        public boolean hasVisualFire() {
            return visualFire;
        }

        @Override
        public void setVisualFire(boolean value) {
            visualFire = value;
        }

        volatile Optional<dev.brms.eris.bridge.SpawnSource> spawnSource = Optional.empty();

        @Override
        public Optional<dev.brms.eris.bridge.SpawnSource> spawnSource() {
            return spawnSource;
        }

        volatile String spawnCategory = "misc";

        @Override
        public String spawnCategory() {
            return spawnCategory;
        }

        volatile String pose = "STANDING";

        @Override
        public String pose() {
            return pose;
        }

        volatile dev.brms.eris.bridge.Wetness wetness = dev.brms.eris.bridge.Wetness.DRY;

        @Override
        public dev.brms.eris.bridge.Wetness wetness() {
            return wetness;
        }

        @Override
        public void setSpawnSource(dev.brms.eris.bridge.SpawnSource source) {
            spawnSource = Optional.of(source);
        }

        final List<Integer> broadcastEvents = new CopyOnWriteArrayList<>();

        @Override
        public void broadcastEvent(int event) {
            broadcastEvents.add(event);
        }

        FakeBridge game;

        /** Non-null for an experience orb of the game's kind. */
        volatile FakeOrb orb;

        @Override
        public Optional<dev.brms.eris.bridge.ExperienceOrbBridge> experienceOrb() {
            return Optional.ofNullable(orb);
        }

        final UUID uuid;
        final String type;
        final int id;
        volatile LocationRecord location;
        volatile Vec3d velocity = Vec3d.ZERO;
        volatile boolean alive = true;
        volatile dev.brms.eris.bridge.EntityOrigin origin;

        @Override
        public Optional<dev.brms.eris.bridge.EntityOrigin> origin() {
            return Optional.ofNullable(origin);
        }

        /** Null: the entity has neither a loot table nor a seed. */
        volatile BlockLoot entityLoot;

        /** A container entity that holds items: a table is refused. */
        volatile boolean holdsItems;

        /** Every loot write that reached the game, in order. */
        final List<String> lootWrites = new CopyOnWriteArrayList<>();

        @Override
        public Optional<BlockLoot> loot() {
            game.requireMain("entity loot");
            return Optional.ofNullable(entityLoot);
        }

        @Override
        public boolean setLootTable(String key) {
            game.requireMain("entity loot table");
            if (entityLoot == null || key != null && holdsItems) {
                return false;
            }
            lootWrites.add("table " + key);
            entityLoot = new BlockLoot(key, entityLoot.seed());
            return true;
        }

        @Override
        public void setLootSeed(long seed) {
            game.requireMain("entity loot seed");
            if (entityLoot != null) {
                lootWrites.add("seed " + seed);
                entityLoot = new BlockLoot(entityLoot.table(), seed);
            }
        }

        @Override
        public boolean isInWorld() {
            return game.worlds.world(location.worldKey()).entities.contains(this);
        }

        volatile String customName;
        volatile FakeEntity vehicle;
        final List<FakeEntity> passengers = new CopyOnWriteArrayList<>();

        /** Every teleport the binding asked for, in order. */
        final List<TeleportRequest> teleports = new CopyOnWriteArrayList<>();

        // Body state of ADR-022.
        volatile int fireTicks;
        volatile int freezeTicks;
        volatile int portalCooldown;
        volatile float fallDistance;
        volatile boolean sneaking;
        volatile int ejected;

        /** Answers even when not alive, as the platform does for exploding TNT. */
        volatile EntityBridge primedBy;

        /** ADR-059: the fake entity holds the wrapper, as the game entity does. */
        volatile Object wrapper;

        @Override
        public void retainWrapper(Object retained) {
            if (alive) {
                wrapper = retained;
            }
        }

        /** ADR-019: kept after removal, as the platform does. */
        volatile byte[] persistentData = new byte[0];

        @Override
        public byte[] persistentData() {
            return persistentData.clone();
        }

        @Override
        public void setPersistentData(byte[] nbt) {
            game.requireMain("entity persistent data");
            if (nbt == null) {
                throw new IllegalArgumentException("Entity persistent data is null");
            }
            try {
                boolean empty = nbt.length == 0 || NbtBytes.read(nbt).isEmpty();
                persistentData = empty ? new byte[0] : nbt.clone();
            } catch (java.io.IOException e) {
                throw new IllegalArgumentException("Entity persistent data is not a compound", e);
            }
        }

        @Override
        public Optional<EntityBridge> primedBy() {
            return Optional.ofNullable(primedBy);
        }

        // ADR-025: owner, tamed state, shooter and the per-class category.
        volatile UUID owner;
        volatile boolean tamed;
        volatile UUID shooter;
        volatile dev.brms.eris.bridge.EntityCategory categoryOverride;
        volatile Boolean tameableOverride;
        volatile dev.brms.eris.bridge.EntityKind kind = dev.brms.eris.bridge.EntityKind.OTHER;
        volatile dev.brms.eris.bridge.HorseBridge horse;

        @Override
        public Optional<dev.brms.eris.bridge.HorseBridge> horse() {
            return Optional.ofNullable(horse);
        }

        /** ADR-057 section 8: present for a cart, told by its kind or a vanilla cart key. */
        final FakeMinecart cart = new FakeMinecart(this);

        @Override
        public Optional<dev.brms.eris.bridge.MinecartBridge> minecart() {
            return kind == dev.brms.eris.bridge.EntityKind.MINECART || type.endsWith("minecart")
                    ? Optional.of(cart)
                    : Optional.empty();
        }

        @Override
        public dev.brms.eris.bridge.EntityKind entityKind() {
            return kind;
        }

        /** ADR-062: present for a boat, told by its kind or a vanilla boat key. */
        final FakeBoat boat = new FakeBoat(this);

        /** The container of a container entity; a vanilla one gets its own when first asked. */
        volatile dev.brms.eris.bridge.InventoryBridge container;

        /** The stack a thrown item stands for. */
        volatile dev.brms.eris.bridge.ItemSnapshot thrown;

        @Override
        public Optional<dev.brms.eris.bridge.BoatBridge> boat() {
            return kind == dev.brms.eris.bridge.EntityKind.BOAT
                            || kind == dev.brms.eris.bridge.EntityKind.CHEST_BOAT
                            || type.endsWith("boat")
                    ? Optional.of(boat)
                    : Optional.empty();
        }

        @Override
        public synchronized Optional<dev.brms.eris.bridge.InventoryBridge> containerInventory() {
            if (container == null) {
                boolean hopper = "minecraft:hopper_minecart".equals(type);
                if (hopper
                        || "minecraft:chest_minecart".equals(type)
                        || kind == dev.brms.eris.bridge.EntityKind.CHEST_BOAT
                        || "minecraft:chest_boat".equals(type)) {
                    container = new FakeItems.FakeInventory(game, hopper ? 5 : 27, null);
                }
            }
            return Optional.ofNullable(container);
        }

        @Override
        public Optional<UUID> ownerUuid() {
            return tameable() || owner != null ? Optional.ofNullable(owner) : Optional.empty();
        }

        @Override
        public boolean tamed() {
            return tameable() && tamed;
        }

        // ADR-027: leash state, mirroring Leashable (a Mob or a boat) over the fake game.
        volatile FakeEntity leashedTo;
        volatile Boolean leashableOverride;
        volatile dev.brms.eris.bridge.BlockRef dispenser;

        /** Every dropLeash/setLeashedTo the binding caused, in order. */
        final List<String> leashCalls = new CopyOnWriteArrayList<>();

        boolean isMob() {
            var c = category();
            return c == dev.brms.eris.bridge.EntityCategory.MOB
                    || c == dev.brms.eris.bridge.EntityCategory.CREATURE
                    || c == dev.brms.eris.bridge.EntityCategory.ANIMAL
                    || c == dev.brms.eris.bridge.EntityCategory.MONSTER;
        }

        boolean leashable() {
            return leashableOverride != null ? leashableOverride : isMob();
        }

        @Override
        public boolean leashed() {
            return leashable() && leashedTo != null;
        }

        @Override
        public Optional<EntityBridge> leashHolder() {
            return leashed() ? Optional.of(leashedTo) : Optional.empty();
        }

        @Override
        public boolean setLeashHolder(EntityBridge holder) {
            game.requireMain("entity leash");
            if (!leashable()) {
                return false;
            }
            if (holder == null) {
                if (!leashed()) {
                    return false;
                }
                leashCalls.add("drop");
                leashedTo = null;
                return true;
            }
            if (!holder.isAlive()) {
                return false;
            }
            if (leashed()) {
                leashCalls.add("drop");
            }
            leashCalls.add("leash:" + holder.uuid());
            leashedTo = (FakeEntity) holder;
            return true;
        }

        @Override
        public Optional<dev.brms.eris.bridge.BlockRef> shooterBlock() {
            return category() == dev.brms.eris.bridge.EntityCategory.PROJECTILE && shooter == null
                    ? Optional.ofNullable(dispenser)
                    : Optional.empty();
        }

        @Override
        public Optional<UUID> shooterUuid() {
            return category() == dev.brms.eris.bridge.EntityCategory.PROJECTILE
                    ? Optional.ofNullable(shooter)
                    : Optional.empty();
        }

        @Override
        public void setOwner(UUID owner) {
            game.requireMain("entity owner");
            if (tameable()) {
                this.tamed = owner != null;
                this.owner = owner;
            }
        }

        @Override
        public void setTamed(boolean tamed) {
            game.requireMain("entity tamed state");
            if (tameable()) {
                this.tamed = tamed;
                if (!tamed) {
                    this.owner = null;
                }
            }
        }

        @Override
        public void setShooter(UUID shooter) {
            game.requireMain("projectile shooter");
            if (category() == dev.brms.eris.bridge.EntityCategory.PROJECTILE) {
                this.shooter = shooter;
                this.dispenser = null;
            }
        }

        @Override
        public dev.brms.eris.bridge.EntityCategory category() {
            if (categoryOverride != null) {
                return categoryOverride;
            }
            Class<?> api = ErisEntity.typeOf(type).getEntityClass();
            if (api == null) {
                return dev.brms.eris.bridge.EntityCategory.OTHER;
            }
            if (org.bukkit.entity.Animals.class.isAssignableFrom(api)) {
                return dev.brms.eris.bridge.EntityCategory.ANIMAL;
            }
            if (org.bukkit.entity.Monster.class.isAssignableFrom(api)) {
                return dev.brms.eris.bridge.EntityCategory.MONSTER;
            }
            if (org.bukkit.entity.Creature.class.isAssignableFrom(api)) {
                return dev.brms.eris.bridge.EntityCategory.CREATURE;
            }
            if (org.bukkit.entity.Mob.class.isAssignableFrom(api)) {
                return dev.brms.eris.bridge.EntityCategory.MOB;
            }
            if (org.bukkit.entity.Projectile.class.isAssignableFrom(api)) {
                return dev.brms.eris.bridge.EntityCategory.PROJECTILE;
            }
            return dev.brms.eris.bridge.EntityCategory.OTHER;
        }

        @Override
        public boolean tameable() {
            if (tameableOverride != null) {
                return tameableOverride;
            }
            Class<?> api = ErisEntity.typeOf(type).getEntityClass();
            return api != null && org.bukkit.entity.Tameable.class.isAssignableFrom(api);
        }

        @Override
        public int fireTicks() {
            return fireTicks;
        }

        @Override
        public void setFireTicks(int ticks) {
            game.requireMain("entity fire ticks");
            fireTicks = ticks;
        }

        @Override
        public int portalCooldown() {
            return portalCooldown;
        }

        @Override
        public void setPortalCooldown(int ticks) {
            portalCooldown = ticks;
        }

        @Override
        public int freezeTicks() {
            return freezeTicks;
        }

        @Override
        public void setFreezeTicks(int ticks) {
            game.requireMain("entity freeze ticks");
            freezeTicks = ticks;
        }

        @Override
        public int maxFreezeTicks() {
            return 140;
        }

        @Override
        public float fallDistance() {
            return fallDistance;
        }

        @Override
        public void setFallDistance(float distance) {
            game.requireMain("entity fall distance");
            fallDistance = distance;
        }

        @Override
        public double eyeHeight() {
            return type.equals("minecraft:player") ? 1.62 : 0.5;
        }

        @Override
        public boolean isSneaking() {
            return sneaking;
        }

        /** A mod's EntityMountEvent refusing every mount of this rider. */
        volatile boolean refusesMounts;

        volatile boolean refusesDismounts;

        @Override
        public boolean startRiding(EntityBridge target, boolean force) {
            game.requireMain("entity ride");
            FakeEntity mount = (FakeEntity) target;
            game.worlds.rides.add("ride " + type + " on " + mount.type + " " + force);
            if (!alive
                    || !mount.alive
                    || !worldKey().equals(mount.worldKey())
                    || vehicle == mount
                    || refusesMounts) {
                return false;
            }
            leave();
            vehicle = mount;
            mount.passengers.add(this);
            return true;
        }

        @Override
        public void stopRiding() {
            game.requireMain("entity dismount");
            game.worlds.rides.add("stop " + type);
            if (!refusesDismounts) {
                leave();
            }
        }

        private void leave() {
            if (vehicle != null) {
                vehicle.passengers.remove(this);
                vehicle = null;
            }
        }

        @Override
        public boolean ejectPassengers() {
            game.requireMain("entity eject");
            boolean any = !passengers.isEmpty();
            passengers.forEach(rider -> rider.vehicle = null);
            passengers.clear();
            if (any) {
                ejected++;
            }
            return any;
        }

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
    /** An area effect cloud; only its potion and radius are kept. */
    static final class FakeRaider implements dev.brms.eris.bridge.RaiderBridge {
        private final FakeBridge game;
        final List<String> writes = new CopyOnWriteArrayList<>();
        volatile dev.brms.eris.bridge.RaidBridge raid;
        volatile int wave;
        volatile dev.brms.eris.bridge.BlockCoord target;
        volatile boolean leader;
        volatile boolean join;
        volatile int outside;
        volatile boolean celebrating;
        volatile String sound = "minecraft:entity.vindicator.celebrate";

        FakeRaider(FakeBridge game) {
            this.game = game;
        }

        private void write(String what) {
            game.requireMain("raider change");
            writes.add(what);
        }

        @Override
        public Optional<dev.brms.eris.bridge.RaidBridge> raid() {
            game.requireMain("raider raid");
            return Optional.ofNullable(raid);
        }

        @Override
        public void setRaid(dev.brms.eris.bridge.RaidBridge value) {
            write("raid");
            raid = value;
        }

        @Override
        public int wave() {
            return wave;
        }

        @Override
        public void setWave(int value) {
            write("wave");
            wave = value;
        }

        @Override
        public Optional<dev.brms.eris.bridge.BlockCoord> patrolTarget() {
            return Optional.ofNullable(target);
        }

        @Override
        public void setPatrolTarget(dev.brms.eris.bridge.BlockCoord value) {
            write("target");
            target = value;
        }

        @Override
        public boolean isPatrolLeader() {
            return leader;
        }

        @Override
        public void setPatrolLeader(boolean value) {
            write("leader");
            leader = value;
        }

        @Override
        public boolean canJoinRaid() {
            return join;
        }

        @Override
        public void setCanJoinRaid(boolean value) {
            write("join");
            join = value;
        }

        @Override
        public int ticksOutsideRaid() {
            return outside;
        }

        @Override
        public void setTicksOutsideRaid(int value) {
            write("outside");
            outside = value;
        }

        @Override
        public boolean isCelebrating() {
            return celebrating;
        }

        @Override
        public void setCelebrating(boolean value) {
            write("celebrating");
            celebrating = value;
        }

        @Override
        public Optional<String> celebrationSoundKey() {
            return Optional.ofNullable(sound);
        }
    }

    /** What a mob has (ADR-072); looks and moves are recorded. */
    static final class FakeMob implements dev.brms.eris.bridge.MobBridge {
        volatile boolean leftHanded = false;

        @Override
        public boolean isLeftHanded() {
            return leftHanded;
        }

        @Override
        public void setLeftHanded(boolean value) {
            leftHanded = value;
        }

        volatile boolean aggressive = false;

        @Override
        public boolean isAggressive() {
            return aggressive;
        }

        @Override
        public void setAggressive(boolean value) {
            aggressive = value;
        }

        volatile boolean aware = true;

        @Override
        public boolean isAware() {
            return aware;
        }

        @Override
        public void setAware(boolean value) {
            aware = value;
        }

        volatile boolean inDaylight = false;

        @Override
        public boolean isInDaylight() {
            return inDaylight;
        }

        volatile Optional<dev.brms.eris.bridge.MobPath> path = Optional.empty();

        @Override
        public Optional<dev.brms.eris.bridge.MobPath> path() {
            return path;
        }

        /** What the mob was told, in order. */
        final List<String> calls = new CopyOnWriteArrayList<>();

        /** Whether the next search finds a way. */
        volatile boolean findsPath = true;

        private final java.util.Set<PathOption> options =
                java.util.EnumSet.of(PathOption.PASS_DOORS);

        @Override
        public void lookAt(dev.brms.eris.bridge.Vec3d place, float yawSpeed, float pitchSpeed) {
            calls.add("look " + place + " " + yawSpeed + " " + pitchSpeed);
        }

        @Override
        public int headYawSpeed() {
            return 10;
        }

        @Override
        public int maxHeadPitch() {
            return 40;
        }

        @Override
        public int experienceReward() {
            return 5;
        }

        @Override
        public Optional<dev.brms.eris.bridge.MobPath> findPath(dev.brms.eris.bridge.Vec3d place) {
            return findsPath
                    ? Optional.of(new dev.brms.eris.bridge.MobPath(List.of(place), 0, true))
                    : Optional.empty();
        }

        @Override
        public Optional<dev.brms.eris.bridge.MobPath> findPath(EntityBridge target) {
            LocationRecord at = target.location();
            return findPath(new dev.brms.eris.bridge.Vec3d(at.x(), at.y(), at.z()));
        }

        @Override
        public boolean moveTo(dev.brms.eris.bridge.Vec3d place, double speed) {
            calls.add("move " + place + " " + speed);
            path = findPath(place);
            return path.isPresent();
        }

        @Override
        public boolean moveTo(EntityBridge target, double speed) {
            calls.add("follow " + target.uuid() + " " + speed);
            path = findPath(target);
            return path.isPresent();
        }

        @Override
        public void stopMoving() {
            path = Optional.empty();
        }

        @Override
        public boolean pathOption(PathOption option) {
            return options.contains(option);
        }

        @Override
        public void setPathOption(PathOption option, boolean allowed) {
            if (allowed) {
                options.add(option);
            } else {
                options.remove(option);
            }
        }
    }

    /** ADR-071 "Mob data". */
    static final class FakeSlime implements dev.brms.eris.bridge.SlimeBridge {
        private final FakeBridge game;

        FakeSlime(FakeBridge game) {
            this.game = game;
        }

        volatile int size = 1;

        @Override
        public int size() {
            return size;
        }

        @Override
        public void setSize(int value) {
            game.requireMain("mob data");
            size = value;
        }

        volatile boolean canWander = true;

        @Override
        public boolean canWander() {
            return canWander;
        }

        @Override
        public void setWander(boolean value) {
            game.requireMain("mob data");
            canWander = value;
        }
    }

    /** ADR-071 "Mob data". */
    static final class FakeSheep implements dev.brms.eris.bridge.SheepBridge {
        private final FakeBridge game;

        FakeSheep(FakeBridge game) {
            this.game = game;
        }

        volatile String color = "white";

        @Override
        public Optional<String> color() {
            return Optional.ofNullable(color);
        }

        @Override
        public void setColor(String value) {
            game.requireMain("mob data");
            color = value;
        }

        volatile boolean sheared;

        @Override
        public boolean sheared() {
            return sheared;
        }

        @Override
        public void setSheared(boolean value) {
            game.requireMain("mob data");
            sheared = value;
        }
    }

    /** ADR-071 "Mob data". */
    static final class FakeShulker implements dev.brms.eris.bridge.ShulkerBridge {
        private final FakeBridge game;

        FakeShulker(FakeBridge game) {
            this.game = game;
        }

        volatile String color;

        @Override
        public Optional<String> color() {
            return Optional.ofNullable(color);
        }

        @Override
        public void setColor(String value) {
            game.requireMain("mob data");
            color = value;
        }

        volatile int peek;

        @Override
        public int peek() {
            return peek;
        }

        @Override
        public void setPeek(int value) {
            game.requireMain("mob data");
            peek = value;
        }

        volatile dev.brms.eris.bridge.BlockSide attachedFace = dev.brms.eris.bridge.BlockSide.DOWN;

        @Override
        public dev.brms.eris.bridge.BlockSide attachedFace() {
            return attachedFace;
        }

        @Override
        public void setAttachedFace(dev.brms.eris.bridge.BlockSide value) {
            game.requireMain("mob data");
            attachedFace = value;
        }
    }

    /** ADR-071 "Mob data". */
    static final class FakePiglin implements dev.brms.eris.bridge.PiglinBridge {
        private final FakeBridge game;

        FakePiglin(FakeBridge game) {
            this.game = game;
        }

        volatile boolean immuneToZombification;

        @Override
        public boolean immuneToZombification() {
            return immuneToZombification;
        }

        @Override
        public void setImmuneToZombification(boolean value) {
            game.requireMain("mob data");
            immuneToZombification = value;
        }

        volatile boolean converting;

        @Override
        public boolean converting() {
            return converting;
        }

        volatile int conversionTicks;

        @Override
        public int conversionTicks() {
            return conversionTicks;
        }

        @Override
        public void setConversionTicks(int value) {
            game.requireMain("mob data");
            conversionTicks = value;
        }

        volatile boolean canHunt = true;

        @Override
        public boolean canHunt() {
            return canHunt;
        }

        @Override
        public void setCanHunt(boolean value) {
            game.requireMain("mob data");
            canHunt = value;
        }

        volatile boolean chargingCrossbow;

        @Override
        public boolean chargingCrossbow() {
            return chargingCrossbow;
        }

        @Override
        public void setChargingCrossbow(boolean value) {
            game.requireMain("mob data");
            chargingCrossbow = value;
        }

        volatile boolean dancing;

        @Override
        public boolean dancing() {
            return dancing;
        }

        /** The last dance asked for, in ticks. */
        volatile long dance;

        @Override
        public void setDancing(long ticks) {
            game.requireMain("mob data");
            dance = ticks;
            dancing = ticks != 0;
        }
    }

    /** ADR-071 "Mob data". */
    static final class FakeDragon implements dev.brms.eris.bridge.EnderDragonBridge {
        private final FakeBridge game;

        FakeDragon(FakeBridge game) {
            this.game = game;
        }

        volatile String phase = "CIRCLING";

        @Override
        public Optional<String> phase() {
            return Optional.ofNullable(phase);
        }

        @Override
        public void setPhase(String value) {
            game.requireMain("mob data");
            phase = value;
        }

        volatile int deathTicks;

        @Override
        public int deathTicks() {
            return deathTicks;
        }

        volatile dev.brms.eris.bridge.BossBarBridge bossBar;

        @Override
        public Optional<dev.brms.eris.bridge.BossBarBridge> bossBar() {
            return Optional.ofNullable(bossBar);
        }
    }

    /** ADR-071 "Mob data". */
    static final class FakeOrb implements dev.brms.eris.bridge.ExperienceOrbBridge {
        private final FakeBridge game;

        FakeOrb(FakeBridge game) {
            this.game = game;
        }

        volatile int value = 1;

        @Override
        public int value() {
            return value;
        }

        @Override
        public void setValue(int value) {
            game.requireMain("mob data");
            value = value;
        }

        volatile int count = 1;

        @Override
        public int count() {
            return count;
        }

        @Override
        public void setCount(int value) {
            game.requireMain("mob data");
            count = value;
        }
    }

    static final class FakeCloud extends FakeEntity {
        dev.brms.eris.bridge.CloudPotion potion = dev.brms.eris.bridge.CloudPotion.EMPTY;
        float radius = 3;

        FakeCloud(FakeBridge game, LocationRecord at) {
            super(game, "minecraft:area_effect_cloud", at);
        }

        @Override
        public Optional<dev.brms.eris.bridge.AreaEffectCloudBridge> areaEffectCloud() {
            return Optional.of(
                    (dev.brms.eris.bridge.AreaEffectCloudBridge)
                            java.lang.reflect.Proxy.newProxyInstance(
                                    FakeCloud.class.getClassLoader(),
                                    new Class<?>[] {
                                        dev.brms.eris.bridge.AreaEffectCloudBridge.class
                                    },
                                    (proxy, method, args) ->
                                            switch (method.getName()) {
                                                case "potion" -> potion;
                                                case "setPotion" -> {
                                                    potion =
                                                            (dev.brms.eris.bridge.CloudPotion)
                                                                    args[0];
                                                    yield null;
                                                }
                                                case "radius" -> radius;
                                                case "setRadius" -> {
                                                    radius = (Float) args[0];
                                                    yield null;
                                                }
                                                default ->
                                                        throw new UnsupportedOperationException(
                                                                method.getName());
                                            }));
        }
    }

    /** An arrow; only its potion and colour are kept. */
    static final class FakeArrow extends FakeEntity {
        dev.brms.eris.bridge.CloudPotion potion = dev.brms.eris.bridge.CloudPotion.EMPTY;
        int color = -1;

        FakeArrow(FakeBridge game, LocationRecord at) {
            super(game, "minecraft:arrow", at);
        }

        @Override
        public Optional<dev.brms.eris.bridge.CloudPotion> arrowPotion() {
            return Optional.of(potion);
        }

        @Override
        public void setArrowPotion(dev.brms.eris.bridge.CloudPotion value) {
            game.requireMain("arrow potion");
            potion = value;
            color = value.color().orElse(-1);
        }

        @Override
        public int arrowColor() {
            return color;
        }
    }

    /** A falling block; only its drop flag is kept. */
    static final class FakeFalling extends FakeEntity {
        boolean drops = true;

        FakeFalling(FakeBridge game, LocationRecord at) {
            super(game, "minecraft:falling_block", at);
        }

        @Override
        public boolean dropsItem() {
            return drops;
        }

        @Override
        public void setDropsItem(boolean value) {
            game.requireMain("falling block drop");
            drops = value;
        }
    }

    static class FakeLiving extends FakeEntity implements LivingEntityBridge {
        @Override
        public Optional<dev.brms.eris.bridge.ArmorStandBridge> armorStand() {
            return views.view(dev.brms.eris.bridge.ArmorStandBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.EndermanBridge> enderman() {
            return views.view(dev.brms.eris.bridge.EndermanBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.CreeperBridge> creeper() {
            return views.view(dev.brms.eris.bridge.CreeperBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.NeutralMobBridge> neutralMob() {
            return views.view(dev.brms.eris.bridge.NeutralMobBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.WardenBridge> warden() {
            return views.view(dev.brms.eris.bridge.WardenBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.WitherBridge> wither() {
            return views.view(dev.brms.eris.bridge.WitherBridge.class);
        }

        @Override
        public Optional<dev.brms.eris.bridge.ZombieBridge> zombie() {
            return views.view(dev.brms.eris.bridge.ZombieBridge.class);
        }

        // ADR-072: kept as the platform keeps them.
        /** Non-null for a mob of the game's kind. */
        volatile FakeMob mob;

        @Override
        public Optional<dev.brms.eris.bridge.MobBridge> mob() {
            return Optional.ofNullable(mob);
        }

        volatile Optional<dev.brms.eris.bridge.ItemUse> itemUse = Optional.empty();

        @Override
        public Optional<dev.brms.eris.bridge.ItemUse> itemUse() {
            return itemUse;
        }

        volatile boolean blocking = false;

        @Override
        public boolean isBlocking() {
            return blocking;
        }

        volatile float bodyYaw = 0;

        @Override
        public float bodyYaw() {
            return bodyYaw;
        }

        @Override
        public void setBodyYaw(float value) {
            bodyYaw = value;
        }

        volatile boolean jumping = false;

        @Override
        public boolean isJumping() {
            return jumping;
        }

        @Override
        public void setJumping(boolean value) {
            jumping = value;
        }

        volatile boolean collidable = true;

        @Override
        public boolean isCollidable() {
            return collidable;
        }

        @Override
        public void setCollidable(boolean value) {
            collidable = value;
        }

        volatile java.util.Set<UUID> collisionExemptions = java.util.Set.of();

        @Override
        public java.util.Set<UUID> collisionExemptions() {
            return collisionExemptions;
        }

        @Override
        public void setCollisionExemptions(java.util.Set<UUID> entities) {
            collisionExemptions = java.util.Set.copyOf(entities);
        }

        /** The types asked for, in order; each is made where the shooter stands. */
        final List<String> projectiles = new CopyOnWriteArrayList<>();

        @Override
        public Optional<EntityBridge> createProjectile(String typeKey) {
            projectiles.add(typeKey);
            Optional<EntityBridge> made =
                    game.worlds
                            .world(location().worldKey())
                            .createEntity(location(), typeKey, false);
            made.ifPresent(projectile -> projectile.setShooter(uuid()));
            return made;
        }

        /** Non-null for a raider of the game's kind. */
        volatile FakeRaider raider;

        @Override
        public Optional<dev.brms.eris.bridge.RaiderBridge> raider() {
            return Optional.ofNullable(raider);
        }

        // ADR-071 "Mob data": each is non-null for a mob of the game's kind.
        volatile FakeSlime slime;

        @Override
        public Optional<dev.brms.eris.bridge.SlimeBridge> slime() {
            return Optional.ofNullable(slime);
        }

        volatile FakeSheep sheep;

        @Override
        public Optional<dev.brms.eris.bridge.SheepBridge> sheep() {
            return Optional.ofNullable(sheep);
        }

        volatile FakeShulker shulker;

        @Override
        public Optional<dev.brms.eris.bridge.ShulkerBridge> shulker() {
            return Optional.ofNullable(shulker);
        }

        volatile FakePiglin piglin;

        @Override
        public Optional<dev.brms.eris.bridge.PiglinBridge> piglin() {
            return Optional.ofNullable(piglin);
        }

        volatile FakeDragon enderDragon;

        @Override
        public Optional<dev.brms.eris.bridge.EnderDragonBridge> enderDragon() {
            return Optional.ofNullable(enderDragon);
        }

        volatile dev.brms.eris.bridge.InventoryBridge carried;

        @Override
        public Optional<dev.brms.eris.bridge.InventoryBridge> carriedInventory() {
            return Optional.ofNullable(carried);
        }

        volatile int arrowsInBody;

        /** Whether each write of the arrows asked the hook, in order. */
        final List<Boolean> arrowAsks = new CopyOnWriteArrayList<>();

        @Override
        public int arrowsInBody() {
            return arrowsInBody;
        }

        @Override
        public void setArrowsInBody(int count, boolean ask) {
            game.requireMain("arrows in body");
            arrowAsks.add(ask);
            arrowsInBody = count;
        }

        volatile boolean saddled;

        @Override
        public boolean isSaddled() {
            return saddled;
        }

        @Override
        public void setSaddled(boolean value) {
            game.requireMain("entity state change");
            saddled = value;
        }

        @Override
        public boolean isGliding() {
            return gliding;
        }

        @Override
        public void setGliding(boolean value) {
            game.requireMain("gliding");
            gliding = value;
        }

        volatile boolean gliding;
        volatile int age;

        @Override
        public int age() {
            return age;
        }

        @Override
        public void setAge(int value) {
            game.requireMain("age");
            age = value;
        }

        volatile boolean swimming;

        @Override
        public boolean isSwimming() {
            return swimming;
        }

        @Override
        public void setSwimming(boolean value) {
            game.requireMain("swimming");
            swimming = value;
        }

        // ADR-027: Mob#getTarget/setTarget and isNoAi over the fake game. A veto simulates a mod's
        // LivingChangeTargetEvent cancelling the write.
        volatile LivingEntityBridge target;
        volatile boolean noAi;
        volatile boolean vetoTargets;

        /** Every target write that reached the game, in order. */
        final List<LivingEntityBridge> targetWrites = new CopyOnWriteArrayList<>();

        @Override
        public Optional<LivingEntityBridge> target() {
            return isMob() ? Optional.ofNullable(target) : Optional.empty();
        }

        @Override
        public void setTarget(LivingEntityBridge target) {
            game.requireMain("mob target");
            if (!isMob() || this.target == target) {
                return;
            }
            targetWrites.add(target);
            if (!vetoTargets) {
                this.target = target;
            }
        }

        @Override
        public boolean hasAi() {
            return isMob() && !noAi;
        }

        @Override
        public void setAi(boolean ai) {
            game.requireMain("mob ai");
            if (isMob()) {
                noAi = !ai;
            }
        }

        volatile double health = 20;
        volatile double maxHealth = 20;
        final List<dev.brms.eris.bridge.EffectInfo> effects = new CopyOnWriteArrayList<>();
        final Map<dev.brms.eris.bridge.EquipmentSlotKind, dev.brms.eris.bridge.ItemSnapshot>
                equipment = new java.util.concurrent.ConcurrentHashMap<>();
        final Map<dev.brms.eris.bridge.EquipmentSlotKind, Float> dropChances =
                new java.util.concurrent.ConcurrentHashMap<>();
        volatile int air = 300;
        final List<String> damage = new CopyOnWriteArrayList<>();

        @Override
        public List<dev.brms.eris.bridge.EffectInfo> effects() {
            return List.copyOf(effects);
        }

        @Override
        public boolean addEffect(dev.brms.eris.bridge.EffectInfo effect) {
            game.requireMain("entity effect");
            if (!effect.key().startsWith("minecraft:")) {
                return false;
            }
            effects.removeIf(e -> e.key().equals(effect.key()));
            effects.add(effect);
            return true;
        }

        @Override
        public boolean removeEffect(String key) {
            game.requireMain("entity effect");
            return effects.removeIf(e -> e.key().equals(key));
        }

        @Override
        public dev.brms.eris.bridge.ItemSnapshot equipment(
                dev.brms.eris.bridge.EquipmentSlotKind slot) {
            game.requireMain("entity equipment");
            return equipment.getOrDefault(
                    slot,
                    dev.brms.eris.bridge.ItemSnapshot.of(
                            dev.brms.eris.bridge.ItemSnapshot.EMPTY_KEY, 0));
        }

        @Override
        public void setEquipment(
                dev.brms.eris.bridge.EquipmentSlotKind slot,
                dev.brms.eris.bridge.ItemSnapshot stack) {
            game.requireMain("entity equipment");
            equipment.put(slot, stack);
        }

        @Override
        public float dropChance(dev.brms.eris.bridge.EquipmentSlotKind slot) {
            return dropChances.getOrDefault(slot, 0.085f);
        }

        @Override
        public void setDropChance(dev.brms.eris.bridge.EquipmentSlotKind slot, float chance) {
            game.requireMain("entity equipment");
            dropChances.put(slot, chance);
        }

        @Override
        public int remainingAir() {
            return air;
        }

        @Override
        public void setRemainingAir(int ticks) {
            game.requireMain("entity air");
            air = ticks;
        }

        @Override
        public int maximumAir() {
            return 300;
        }

        @Override
        public void damage(double amount, EntityBridge source) {
            game.requireMain("entity damage");
            damage.add(amount + "|" + (source == null ? "none" : source.typeKey()));
            health = Math.max(0, health - amount);
        }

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

    /** A world border with plain fields. */
    static final class FakeBorder implements dev.brms.eris.bridge.WorldBorderBridge {
        volatile double size = 59999968;
        volatile double centerX;
        volatile double centerZ;
        volatile double damageBuffer = 5;
        volatile double damageAmount = 0.2;
        volatile int warningDistance = 5;
        volatile int warningTime = 15;
        volatile long lastLerpSeconds;

        @Override
        public double size() {
            return size;
        }

        @Override
        public void setSize(double size) {
            this.size = size;
        }

        @Override
        public void setSize(double size, long seconds) {
            this.size = size;
            this.lastLerpSeconds = seconds;
        }

        @Override
        public double centerX() {
            return centerX;
        }

        @Override
        public double centerZ() {
            return centerZ;
        }

        @Override
        public void setCenter(double x, double z) {
            centerX = x;
            centerZ = z;
        }

        @Override
        public double damageBuffer() {
            return damageBuffer;
        }

        @Override
        public void setDamageBuffer(double blocks) {
            damageBuffer = blocks;
        }

        @Override
        public double damageAmount() {
            return damageAmount;
        }

        @Override
        public void setDamageAmount(double perSecond) {
            damageAmount = perSecond;
        }

        @Override
        public int warningDistance() {
            return warningDistance;
        }

        @Override
        public void setWarningDistance(int blocks) {
            warningDistance = blocks;
        }

        @Override
        public int warningTime() {
            return warningTime;
        }

        @Override
        public void setWarningTime(int seconds) {
            warningTime = seconds;
        }
    }
}
