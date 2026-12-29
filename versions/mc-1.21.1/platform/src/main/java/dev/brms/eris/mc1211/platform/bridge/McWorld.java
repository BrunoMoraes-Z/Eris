// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockCoord;
import dev.brms.eris.bridge.BlockHit;
import dev.brms.eris.bridge.BlockLoot;
import dev.brms.eris.bridge.Box3d;
import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.ChunkCapture;
import dev.brms.eris.bridge.ChunkCoord;
import dev.brms.eris.bridge.DimensionTraits;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameRuleChange;
import dev.brms.eris.bridge.LightningStrike;
import dev.brms.eris.bridge.LocationRecord;
import dev.brms.eris.bridge.ParticleBurst;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.RayFluids;
import dev.brms.eris.bridge.TimeSkip;
import dev.brms.eris.bridge.Vec3d;
import dev.brms.eris.bridge.WeatherChange;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.bridge.WorldEnvironment;
import dev.brms.eris.mc1211.platform.BlockEntityPluginData;
import dev.brms.eris.mc1211.platform.BlockEntityTypedData;
import dev.brms.eris.mc1211.platform.LevelPvpOverride;
import dev.brms.eris.mc1211.platform.LightningMixinSupport;
import dev.brms.eris.mc1211.platform.world.RuntimeLevel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.random.RandomGenerator;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.features.EndFeatures;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundLevelEventPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LightningBolt;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChorusFlowerBlock;
import net.minecraft.world.level.chunk.ChunkAccess;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.dimension.DimensionType;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.entity.PartEntity;

/**
 * A world by dimension key. The immutable facts (name, UID, environment, seed, heights) are read
 * once when the level first loads; the live {@code ServerLevel} is a volatile reference set on
 * {@code LevelEvent.Load} and cleared on {@code Unload}, so the object stays valid across an unload
 * and a reload of the same key (contract) and {@code @AnyThread} reads touch only fields the game
 * itself reads from other threads.
 *
 * <p>Off-thread collection reads: players are a copy-on-write list refreshed on join, quit, world
 * change and respawn; loaded chunks are a concurrent set maintained from {@code ChunkEvent}; the
 * entities are an array the platform rebuilds at the end of each tick while an off-thread caller
 * has asked within the last {@link #MIRROR_TICKS} ticks (ADR-009 decision 2). The first off-thread
 * call before any rebuild sees an empty list.
 */
final class McWorld implements WorldBridge {
    @Override
    public void playLevelEvent(LocationRecord at, int eventId, int data, int radius) {
        bridge.requireMainThread("level event");
        ServerLevel current = level;
        if (current == null) {
            return;
        }
        // Not Level#levelEvent: its radius is fixed and it can exclude a player (ADR-022 Amendment
        // C).
        ClientboundLevelEventPacket packet =
                new ClientboundLevelEventPacket(
                        eventId, BlockPos.containing(at.x(), at.y(), at.z()), data, false);
        double limit = (double) radius * radius;
        for (ServerPlayer player : current.players()) {
            if (player.connection != null
                    && player.distanceToSqr(at.x(), at.y(), at.z()) <= limit) {
                player.connection.send(packet);
            }
        }
    }

    @Override
    public void playSound(
            LocationRecord at,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed) {
        bridge.requireMainThread("world sound");
        ServerLevel current = level;
        var sound = Sounds.holder(soundKey);
        if (current == null || sound == null) {
            return;
        }
        // The game's own path, so NeoForge's PlayLevelSoundEvent reaches mods (ADR-056).
        current.playSeededSound(
                null,
                at.x(),
                at.y(),
                at.z(),
                sound,
                net.minecraft.sounds.SoundSource.valueOf(category),
                volume,
                pitch,
                seed);
    }

    @Override
    public void playSound(
            dev.brms.eris.bridge.EntityBridge emitter,
            String soundKey,
            String category,
            float volume,
            float pitch,
            long seed) {
        bridge.requireMainThread("world sound");
        ServerLevel current = level;
        var sound = Sounds.holder(soundKey);
        Entity entity = emitter instanceof McEntity wrapper ? wrapper.live() : null;
        if (current == null || sound == null || entity == null || entity.level() != current) {
            return;
        }
        current.playSeededSound(
                null,
                entity,
                sound,
                net.minecraft.sounds.SoundSource.valueOf(category),
                volume,
                pitch,
                seed);
    }

    // --- ADR-066 ------------------------------------------------------------------------------

    @Override
    public Optional<BlockHit> rayTraceBlocks(
            Vec3d from,
            Vec3d to,
            RayFluids fluids,
            boolean collidersOnly,
            Predicate<BlockCoord> filter) {
        bridge.requireMainThread("ray trace");
        ServerLevel current = level;
        return current == null
                ? Optional.empty()
                : McRays.clip(this, current, from, to, fluids, collidersOnly, filter);
    }

    @Override
    public boolean hasCollisions(Box3d box) {
        bridge.requireMainThread("collision check");
        ServerLevel current = level;
        return current != null
                && !current.noCollision(
                        new AABB(
                                box.min().x(),
                                box.min().y(),
                                box.min().z(),
                                box.max().x(),
                                box.max().y(),
                                box.max().z()));
    }

    @Override
    public void spawnParticles(
            ParticleBurst burst, List<PlayerBridge> receivers, PlayerBridge source) {
        bridge.requireMainThread("particle spawn");
        ServerLevel current = level;
        if (current == null) {
            return;
        }
        ParticleOptions options = McParticles.options(bridge, burst);
        if (options == null) {
            return;
        }
        List<ServerPlayer> targets;
        if (receivers == null) {
            targets = current.players();
        } else {
            targets = new ArrayList<>(receivers.size());
            for (PlayerBridge receiver : receivers) {
                if (receiver instanceof McPlayer wrapper && wrapper.livePlayer() != null) {
                    targets.add(wrapper.livePlayer());
                }
            }
        }
        Vec3d at = burst.position();
        Vec3d offset = burst.offset();
        for (ServerPlayer player : targets) {
            if (player.connection == null
                    || (source != null
                            && !bridge.visibility().canSee(player.getUUID(), source.uuid()))) {
                continue;
            }
            // Skips another level and applies the game's 32 or 512 blocks.
            current.sendParticles(
                    player,
                    options,
                    burst.force(),
                    at.x(),
                    at.y(),
                    at.z(),
                    burst.count(),
                    offset.x(),
                    offset.y(),
                    offset.z(),
                    burst.extra());
        }
    }

    @Override
    public List<ChunkCoord> forcedChunks() {
        bridge.requireMainThread("forced chunk read");
        ServerLevel current = level;
        if (current == null) {
            return List.of();
        }
        List<ChunkCoord> forced = new ArrayList<>();
        for (long packed : current.getForcedChunks()) {
            forced.add(new ChunkCoord(ChunkPos.getX(packed), ChunkPos.getZ(packed)));
        }
        return List.copyOf(forced);
    }

    @Override
    public boolean setChunkForced(int chunkX, int chunkZ, boolean forced) {
        bridge.requireMainThread("forced chunk change");
        ServerLevel current = level;
        // Looked at first: ServerLevel#setChunkForced with nothing to change marks the saved data
        // clean and earlier marks are not saved (MC-143952).
        if (current == null
                || current.getForcedChunks().contains(ChunkPos.asLong(chunkX, chunkZ)) == forced) {
            return false;
        }
        return current.setChunkForced(chunkX, chunkZ, forced);
    }

    // --- ADR-066 Amendment A: chunk tickets of plugins ---------------------------------------

    @Override
    public boolean addPluginTicket(int chunkX, int chunkZ, String owner) {
        bridge.requireMainThread("plugin chunk ticket");
        ServerLevel current = level;
        if (current == null || current instanceof RuntimeLevel made && made.unloading()) {
            return false;
        }
        McPluginTickets tickets = pluginTickets;
        if (tickets == null) {
            tickets = new McPluginTickets(current);
            pluginTickets = tickets;
        }
        // Recorded first: a handler of the load below may add or remove tickets itself. A second
        // owner adds no game ticket, but the chunk is loaded when this returns for it too.
        boolean added = tickets.add(chunkX, chunkZ, owner);
        if (added) {
            chunk(chunkX, chunkZ, true);
        }
        return added;
    }

    @Override
    public boolean removePluginTicket(int chunkX, int chunkZ, String owner) {
        bridge.requireMainThread("plugin chunk ticket");
        McPluginTickets tickets = pluginTickets;
        return tickets != null && tickets.remove(chunkX, chunkZ, owner);
    }

    @Override
    public void removePluginTickets(String owner) {
        McPluginTickets tickets = pluginTickets;
        // Without a ticket nothing is touched, whatever thread releases a plugin that never held
        // one.
        if (tickets != null) {
            bridge.requireMainThread("plugin chunk ticket release");
            tickets.removeAll(owner);
        }
    }

    @Override
    public List<String> pluginTicketOwners(int chunkX, int chunkZ) {
        McPluginTickets tickets = pluginTickets;
        return tickets == null ? List.of() : tickets.owners(chunkX, chunkZ);
    }

    @Override
    public Map<String, List<ChunkCoord>> pluginTickets() {
        McPluginTickets tickets = pluginTickets;
        return tickets == null ? Map.of() : tickets.byOwner();
    }

    /** The record of the level, or {@code null} when no plugin ever held a chunk of it. */
    McPluginTickets pluginTicketRecord() {
        return pluginTickets;
    }

    void dropPluginTickets() {
        McPluginTickets tickets = pluginTickets;
        if (tickets != null) {
            pluginTickets = null;
            tickets.drop();
        }
    }

    @Override
    public DimensionTraits dimensionTraits() {
        return traits;
    }

    @Override
    public boolean isDay() {
        ServerLevel current = level;
        return current != null && current.isDay();
    }

    @Override
    public boolean isHardcore() {
        return server.getWorldData().isHardcore();
    }

    @Override
    public boolean spawnsMonsters() {
        ServerLevel current = level;
        return current != null && current.getChunkSource().spawnEnemies;
    }

    @Override
    public boolean spawnsAnimals() {
        ServerLevel current = level;
        return current != null && current.getChunkSource().spawnFriendlies;
    }

    @Override
    public void setSpawnFlags(boolean monsters, boolean animals) {
        bridge.requireMainThread("spawn flag change");
        ServerLevel current = level;
        if (current != null) {
            current.setSpawnSettings(monsters, animals);
        }
    }

    @Override
    public boolean placeFeature(int x, int y, int z, String featureKey, RandomGenerator random) {
        bridge.requireMainThread("feature placement");
        ServerLevel current = level;
        ResourceLocation id = ResourceLocation.tryParse(featureKey);
        if (current == null || id == null) {
            return false;
        }
        BlockPos pos = new BlockPos(x, y, z);
        // As Paper: the chorus plant is grown, its configured feature asks for end stone below.
        if (id.equals(EndFeatures.CHORUS_PLANT.location())) {
            ChorusFlowerBlock.generatePlant(current, pos, new McRandom(random), 8);
            return true;
        }
        var feature =
                current.registryAccess()
                        .registryOrThrow(Registries.CONFIGURED_FEATURE)
                        .getOptional(id);
        return feature.isPresent()
                && feature.get()
                        .place(
                                current,
                                current.getChunkSource().getGenerator(),
                                new McRandom(random),
                                pos);
    }

    private static DimensionTraits traitsOf(ServerLevel level) {
        DimensionType type = level.dimensionType();
        return new DimensionTraits(
                type.natural(),
                type.bedWorks(),
                type.respawnAnchorWorks(),
                type.piglinSafe(),
                type.ultraWarm(),
                type.hasCeiling(),
                type.hasRaids(),
                type.hasFixedTime());
    }

    /** How long an off-thread request keeps the entity mirror alive, in ticks. */
    static final int MIRROR_TICKS = 40;

    private static volatile Map<String, GameRules.Key<?>> ruleKeys;

    // The game keeps only the visual flag, which its own harmless bolts share (ADR-050). Weak: a
    // bolt lives a few ticks.
    private static final Set<LightningBolt> EFFECT_BOLTS =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private final ErisGameBridge bridge;
    private final MinecraftServer server;
    private final String key;
    private final String name;
    private final UUID uuid;
    private final WorldEnvironment environment;
    private final long seed;
    private final int minHeight;
    private final int maxHeight;
    private final java.nio.file.Path folder;
    private volatile ServerLevel level;
    private volatile DimensionTraits traits;
    private volatile McPluginTickets pluginTickets;
    private volatile List<PlayerBridge> playerSnapshot = List.of();
    private volatile Entity[] entityMirror = new Entity[0];
    private volatile long mirrorDemand = Long.MIN_VALUE;

    /** The chunks between their {@code ChunkEvent.Load} and {@code Unload}. */
    private final Map<Long, LevelChunk> loadedChunks = new ConcurrentHashMap<>();

    /**
     * The chunks whose {@code ChunkEvent.Unload} is being dispatched. The event fires before the
     * save, so loading such a chunk again would read the old file and make it live, losing the last
     * changes: the object the game is unloading answers instead. Only during the event, because the
     * game drops the light and the ticks of the object right after it.
     */
    private final Map<Long, LevelChunk> unloadingChunks = new ConcurrentHashMap<>();

    /**
     * The chunk loads and entity loads noted and not yet delivered to plugins (ADR-070 track K).
     * Server thread only.
     */
    private final Map<Long, ErisChunkHooks.Pending> pendingLoads = new java.util.LinkedHashMap<>();

    private final java.util.Set<Long> pendingEntities = new java.util.LinkedHashSet<>();

    /** The unloads plugins were asked about not long ago (ADR-070 track K). */
    private final AskedChunks<ErisChunkHooks.Asked> askedUnloads = new AskedChunks<>();

    private final AskedChunks<Integer> askedEntityUnloads = new AskedChunks<>();

    McWorld(
            ErisGameBridge bridge,
            ServerLevel level,
            String name,
            UUID uuid,
            WorldEnvironment environment,
            java.nio.file.Path folder) {
        this.bridge = bridge;
        this.server = bridge.server();
        this.key = level.dimension().location().toString();
        this.name = name;
        this.uuid = uuid;
        this.environment = environment;
        this.folder = folder;
        this.seed = level.getSeed();
        this.minHeight = level.getMinBuildHeight();
        this.maxHeight = level.getMaxBuildHeight();
        this.traits = traitsOf(level);
        this.level = level;
    }

    void attach(ServerLevel loaded) {
        // The record belongs to the level: a world being created is attached twice with one level.
        McPluginTickets tickets = pluginTickets;
        if (tickets != null && tickets.level() != loaded) {
            dropPluginTickets();
        }
        this.traits = traitsOf(loaded);
        this.level = loaded;
    }

    void detach() {
        dropPluginTickets();
        this.level = null;
        this.playerSnapshot = List.of();
        this.entityMirror = new Entity[0];
        this.loadedChunks.clear();
        this.unloadingChunks.clear();
        this.pendingLoads.clear();
        this.pendingEntities.clear();
        this.askedUnloads.clear();
        this.askedEntityUnloads.clear();
    }

    AskedChunks<ErisChunkHooks.Asked> askedUnloads() {
        return askedUnloads;
    }

    AskedChunks<Integer> askedEntityUnloads() {
        return askedEntityUnloads;
    }

    Map<Long, ErisChunkHooks.Pending> pendingLoads() {
        return pendingLoads;
    }

    java.util.Set<Long> pendingEntities() {
        return pendingEntities;
    }

    /** The chunk between its load and unload events at {@code pos}, or null. */
    LevelChunk loadedChunk(long pos) {
        return loadedChunks.get(pos);
    }

    /** While plugins are asked about an unload: a load must answer this object, with no ticket. */
    void chunkOffered(LevelChunk chunk) {
        unloadingChunks.put(chunk.getPos().toLong(), chunk);
    }

    void chunkWithdrawn(LevelChunk chunk) {
        unloadingChunks.remove(chunk.getPos().toLong(), chunk);
    }

    ServerLevel levelOrNull() {
        return level;
    }

    void chunkLoaded(LevelChunk chunk) {
        long key = chunk.getPos().toLong();
        unloadingChunks.remove(key);
        loadedChunks.put(key, chunk);
    }

    /** First in the unload event: the chunk still counts as loaded until the last listener. */
    void chunkUnloading(LevelChunk chunk) {
        unloadingChunks.put(chunk.getPos().toLong(), chunk);
    }

    /** Last in the unload event. */
    void chunkUnloaded(LevelChunk chunk) {
        long key = chunk.getPos().toLong();
        loadedChunks.remove(key);
        unloadingChunks.remove(key);
    }

    /**
     * The chunk whose unload event is running, if any: it must be used instead of loading again.
     */
    LevelChunk unloadingChunk(int chunkX, int chunkZ) {
        return unloadingChunks.get(net.minecraft.world.level.ChunkPos.asLong(chunkX, chunkZ));
    }

    void setPlayers(List<PlayerBridge> players) {
        this.playerSnapshot = players;
    }

    /** Rebuilds the entity mirror at the end of a tick when someone asked recently. */
    void rebuildMirror(long tick) {
        ServerLevel current = level;
        if (current == null || tick - mirrorDemand > MIRROR_TICKS) {
            return;
        }
        List<Entity> all = new ArrayList<>();
        for (Entity entity : current.getAllEntities()) {
            all.add(entity);
        }
        entityMirror = all.toArray(new Entity[0]);
    }

    private Entity[] mirror() {
        mirrorDemand = server.getTickCount();
        bridge.ensureMirrorListener();
        return entityMirror;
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
        return seed;
    }

    @Override
    public int minHeight() {
        return minHeight;
    }

    @Override
    public int maxHeight() {
        return maxHeight;
    }

    @Override
    public boolean isLoaded() {
        return level != null;
    }

    @Override
    public LocationRecord spawn() {
        ServerLevel current = level;
        if (current == null) {
            return new LocationRecord(key, 0, 0, 0, 0, 0);
        }
        BlockPos pos = current.getSharedSpawnPos();
        return new LocationRecord(
                key, pos.getX(), pos.getY(), pos.getZ(), current.getSharedSpawnAngle(), 0);
    }

    @Override
    public boolean setSpawn(LocationRecord spawn) {
        bridge.requireMainThread("world spawn");
        ServerLevel current = level;
        // Only the overworld stores a spawn (ADR-058): elsewhere setDefaultSpawnPos would still add
        // a spawn ticket and send a compass position to every player.
        if (current == null
                || current.dimension() != Level.OVERWORLD
                || !spawn.worldKey().equals(key)) {
            return false;
        }
        current.setDefaultSpawnPos(
                BlockPos.containing(spawn.x(), spawn.y(), spawn.z()), spawn.yaw());
        return true;
    }

    // --- ADR-058: what Multiverse-Core needs -----------------------------------------------

    @Override
    public Difficulty difficulty() {
        ServerLevel current = level;
        return current == null
                ? Difficulty.PEACEFUL
                : Difficulty.values()[server.getWorldData().getDifficulty().ordinal()];
    }

    @Override
    public boolean setDifficulty(Difficulty difficulty) {
        bridge.requireMainThread("difficulty change");
        ServerLevel current = level;
        if (current == null) {
            return false;
        }
        net.minecraft.world.Difficulty effective =
                server.isHardcore()
                        ? net.minecraft.world.Difficulty.HARD
                        : net.minecraft.world.Difficulty.valueOf(difficulty.name());
        // Setting the current one would still resend it to every player.
        if (server.getWorldData().getDifficulty() == effective) {
            return true;
        }
        if (current.dimension() != Level.OVERWORLD) {
            return false;
        }
        server.setDifficulty(effective, true);
        return true;
    }

    @Override
    public boolean pvpAllowed() {
        ServerLevel current = level;
        if (current == null) {
            return false;
        }
        Boolean override = ((LevelPvpOverride) current).eris$pvpOverride();
        return override == null ? server.isPvpAllowed() : override;
    }

    @Override
    public void setPvpAllowed(boolean allowed) {
        bridge.requireMainThread("world PvP change");
        ServerLevel current = level;
        if (current != null) {
            ((LevelPvpOverride) current).eris$pvpOverride(allowed);
        }
    }

    @Override
    public Optional<String> gameRuleDefault(String ruleName) {
        GameRules.Key<?> ruleKey = ruleKey(ruleName);
        // A fresh GameRules holds the value every rule has in a new world.
        return ruleKey == null
                ? Optional.empty()
                : Optional.of(new GameRules().getRule(ruleKey).serialize());
    }

    @Override
    public double coordinateScale() {
        ServerLevel current = level;
        return current == null ? 1.0 : current.dimensionType().coordinateScale();
    }

    @Override
    public boolean hasSkyLight() {
        ServerLevel current = level;
        return current != null && current.dimensionType().hasSkyLight();
    }

    @Override
    public boolean isFlat() {
        ServerLevel current = level;
        return current != null && current.isFlat();
    }

    @Override
    public boolean generatesStructures() {
        ServerLevel current = level;
        if (current instanceof RuntimeLevel made) {
            return made.worldOptions().generateStructures();
        }
        return current != null && server.getWorldData().worldGenOptions().generateStructures();
    }

    @Override
    public long fullTime() {
        ServerLevel current = level;
        return current == null ? 0 : current.getGameTime();
    }

    @Override
    public long dayTime() {
        ServerLevel current = level;
        return current == null ? 0 : Math.floorMod(current.getDayTime(), 24000L);
    }

    @Override
    public void setDayTime(long ticks) {
        bridge.requireMainThread("world time");
        ServerLevel current = level;
        if (current == null) {
            return;
        }
        // Paper's CraftWorld#setTime: move to the requested time of day, keeping the day count.
        long margin = Math.floorMod(ticks - current.getDayTime(), 24000L);
        skipDayTime(current, margin);
    }

    /** A plugin's time jump, which Paper announces as {@code TimeSkipEvent}. */
    private void skipDayTime(ServerLevel current, long amount) {
        TimeSkip skip = bridge.worldHooksImpl().timeSkip(current, TimeSkip.Cause.CUSTOM, amount);
        if (skip == null) {
            current.setDayTime(current.getDayTime() + amount);
        } else if (!skip.cancelled()) {
            current.setDayTime(current.getDayTime() + skip.amount());
        }
    }

    @Override
    public long dayTimeTotal() {
        ServerLevel current = level;
        return current == null ? 0 : current.getDayTime();
    }

    @Override
    public void dayTimeTotal(long ticks) {
        bridge.requireMainThread("world time");
        ServerLevel current = level;
        if (current != null) {
            skipDayTime(current, ticks - current.getDayTime());
        }
    }

    @Override
    public boolean isRaining() {
        ServerLevel current = level;
        return current != null && current.getLevelData().isRaining();
    }

    @Override
    public boolean isThundering() {
        ServerLevel current = level;
        return current != null && current.getLevelData().isThundering();
    }

    @Override
    public void setRaining(boolean raining) {
        bridge.requireMainThread("world weather");
        ServerLevel current = level;
        var data = levelData();
        if (current == null || data == null) {
            return;
        }
        // Paper's setStorm (build 133): ask as PLUGIN, write one value, and zero its timer and the
        // clear timer whatever the answer, so the game draws fresh durations.
        if (bridge.worldHooksImpl()
                .allows(
                        current,
                        data,
                        WeatherChange.Kind.RAIN,
                        raining,
                        WeatherChange.Cause.PLUGIN)) {
            data.setRaining(raining);
        }
        data.setRainTime(0);
        data.setClearWeatherTime(0);
    }

    @Override
    public void setThundering(boolean thundering) {
        bridge.requireMainThread("world weather");
        ServerLevel current = level;
        var data = levelData();
        if (current == null || data == null) {
            return;
        }
        if (bridge.worldHooksImpl()
                .allows(
                        current,
                        data,
                        WeatherChange.Kind.THUNDER,
                        thundering,
                        WeatherChange.Cause.PLUGIN)) {
            data.setThundering(thundering);
        }
        data.setThunderTime(0);
        data.setClearWeatherTime(0);
    }

    @Override
    public Optional<String> gameRule(String ruleName) {
        ServerLevel current = level;
        if (current == null) {
            return Optional.empty();
        }
        GameRules.Key<?> ruleKey = ruleKey(ruleName);
        return ruleKey == null
                ? Optional.empty()
                : Optional.of(current.getGameRules().getRule(ruleKey).serialize());
    }

    private static GameRules.Key<?> ruleKey(String ruleName) {
        Map<String, GameRules.Key<?>> keys = ruleKeys;
        GameRules.Key<?> found = keys == null ? null : keys.get(ruleName);
        if (found == null) {
            // Mods register rules during startup; a miss rebuilds the table once per lookup.
            Map<String, GameRules.Key<?>> fresh = new ConcurrentHashMap<>();
            GameRules.visitGameRuleTypes(
                    new GameRules.GameRuleTypeVisitor() {
                        @Override
                        public <T extends GameRules.Value<T>> void visit(
                                GameRules.Key<T> ruleKey, GameRules.Type<T> type) {
                            fresh.put(ruleKey.getId(), ruleKey);
                        }
                    });
            ruleKeys = fresh;
            found = fresh.get(ruleName);
        }
        return found;
    }

    @Override
    public List<PlayerBridge> players() {
        ServerLevel current = level;
        if (current == null) {
            return List.of();
        }
        if (!server.isSameThread()) {
            return playerSnapshot;
        }
        List<ServerPlayer> inWorld = current.players();
        List<PlayerBridge> result = new ArrayList<>(inWorld.size());
        for (ServerPlayer player : inWorld) {
            result.add(bridge.wrap(player));
        }
        return result;
    }

    @Override
    public List<EntityBridge> entities() {
        ServerLevel current = level;
        if (current == null) {
            return List.of();
        }
        List<EntityBridge> result = new ArrayList<>();
        if (server.isSameThread()) {
            for (Entity entity : current.getAllEntities()) {
                result.add(bridge.entity(entity));
            }
        } else {
            for (Entity entity : mirror()) {
                result.add(bridge.entity(entity));
            }
        }
        return result;
    }

    /** The entities in one chunk, from the game on the server thread, from the mirror elsewhere. */
    List<EntityBridge> entitiesIn(int chunkX, int chunkZ) {
        ServerLevel current = level;
        if (current == null) {
            return List.of();
        }
        List<EntityBridge> result = new ArrayList<>();
        if (server.isSameThread()) {
            LevelChunk chunk = current.getChunkSource().getChunkNow(chunkX, chunkZ);
            if (chunk == null) {
                return List.of();
            }
            net.minecraft.world.phys.AABB box =
                    new net.minecraft.world.phys.AABB(
                            chunkX * 16.0,
                            minHeight,
                            chunkZ * 16.0,
                            chunkX * 16.0 + 16,
                            maxHeight,
                            chunkZ * 16.0 + 16);
            for (Entity entity : current.getEntities((Entity) null, box, e -> true)) {
                if (entity.chunkPosition().x == chunkX && entity.chunkPosition().z == chunkZ) {
                    result.add(bridge.entity(entity));
                }
            }
        } else {
            for (Entity entity : mirror()) {
                if (entity.chunkPosition().x == chunkX && entity.chunkPosition().z == chunkZ) {
                    result.add(bridge.entity(entity));
                }
            }
        }
        return result;
    }

    @Override
    public Optional<EntityBridge> entity(UUID entityId) {
        ServerLevel current = level;
        if (current == null) {
            return Optional.empty();
        }
        if (server.isSameThread()) {
            Entity entity = current.getEntity(entityId);
            return entity == null ? Optional.empty() : Optional.of(bridge.entity(entity));
        }
        for (Entity entity : mirror()) {
            if (entity.getUUID().equals(entityId)) {
                return Optional.of(bridge.entity(entity));
            }
        }
        return Optional.empty();
    }

    @Override
    public boolean isChunkLoaded(int chunkX, int chunkZ) {
        ServerLevel current = level;
        if (current == null) {
            return false;
        }
        // Not ServerChunkCache#hasChunk: that reads the ticket level, which says yes for a chunk
        // that is still being generated.
        if (server.isSameThread() && current.getChunkSource().getChunkNow(chunkX, chunkZ) != null) {
            return true;
        }
        // ChunkEvent.Load fires when the chunk reaches FULL, a moment before the game's visible
        // chunk map reports it.
        return loadedChunks.containsKey(net.minecraft.world.level.ChunkPos.asLong(chunkX, chunkZ));
    }

    @Override
    public List<ChunkBridge> loadedChunks() {
        List<ChunkBridge> result = new ArrayList<>(loadedChunks.size());
        for (long packed : loadedChunks.keySet()) {
            result.add(
                    new McChunk(
                            bridge,
                            this,
                            net.minecraft.world.level.ChunkPos.getX(packed),
                            net.minecraft.world.level.ChunkPos.getZ(packed)));
        }
        return result;
    }

    @Override
    public Optional<ChunkBridge> chunk(int chunkX, int chunkZ, boolean generate) {
        bridge.requireMainThread("chunk load");
        ChunkAccess chunk = bridge.chunkLoads().loadNow(this, chunkX, chunkZ, generate);
        return chunk == null
                ? Optional.empty()
                : Optional.of(new McChunk(bridge, this, chunkX, chunkZ));
    }

    @Override
    public CompletableFuture<Optional<ChunkBridge>> chunkAsync(
            int chunkX, int chunkZ, boolean generate, boolean urgent) {
        return bridge.chunkLoads().load(this, chunkX, chunkZ, generate, urgent);
    }

    // --- Blocks (ADR-022) -------------------------------------------------------------------

    private volatile McBorder border;

    @Override
    @SuppressWarnings("deprecation") // Level#getSeaLevel is what Paper reads (build 133)
    public int seaLevel() {
        ServerLevel current = level;
        return current == null ? 63 : current.getSeaLevel();
    }

    @Override
    public int logicalHeight() {
        ServerLevel current = level;
        return current == null ? maxHeight - minHeight : current.dimensionType().logicalHeight();
    }

    /**
     * The chunk at a position when it is loaded and fully published, read without blocking from any
     * thread: the holder comes from the game's volatile visible-chunk map and its full-chunk future
     * is polled, never joined. {@code ServerChunkCache#getChunkNow} answers null off the server
     * thread, which is why it is not used.
     */
    private net.minecraft.world.level.chunk.LevelChunk publishedChunk(int blockX, int blockZ) {
        ServerLevel current = level;
        if (current == null) {
            return null;
        }
        var holder =
                current.getChunkSource()
                        .chunkMap
                        .getVisibleChunkIfPresent(
                                net.minecraft.world.level.ChunkPos.asLong(
                                        blockX >> 4, blockZ >> 4));
        if (holder == null) {
            return null;
        }
        return holder.getFullChunkFuture()
                .getNow(net.minecraft.server.level.ChunkHolder.UNLOADED_LEVEL_CHUNK)
                .orElse(null);
    }

    /**
     * Paper's rules for a read from any thread (build 133): on the server thread the plain read;
     * elsewhere a loaded chunk is read racily (retried once when it tears), an unloaded one costs a
     * hop to the server thread, without a time limit (ADR-022 Amendment F).
     */
    private <T> T read(
            String operation,
            int x,
            int z,
            java.util.function.Function<net.minecraft.world.level.chunk.LevelChunk, T> loaded,
            java.util.function.Supplier<T> onServerThread) {
        if (server.isSameThread()) {
            return onServerThread.get();
        }
        bridge.asyncReads().warnOnce(operation);
        net.minecraft.world.level.chunk.LevelChunk chunk = publishedChunk(x, z);
        if (chunk != null) {
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    return loaded.apply(chunk);
                } catch (RuntimeException torn) {
                    // A palette read raced a writer: look again, then take the slow path.
                }
            }
        }
        return bridge.asyncReads().hop(onServerThread);
    }

    @Override
    public String blockState(int x, int y, int z) {
        ServerLevel current = level;
        if (current == null) {
            return "minecraft:air";
        }
        BlockPos pos = new BlockPos(x, y, z);
        return read(
                "block read",
                x,
                z,
                chunk -> McBlocks.format(chunk.getBlockState(pos)),
                () -> McBlocks.format(current.getBlockState(pos)));
    }

    @Override
    public Optional<BlockLoot> blockLoot(int x, int y, int z) {
        ServerLevel current = level;
        if (current == null) {
            return Optional.empty();
        }
        BlockPos pos = new BlockPos(x, y, z);
        return read(
                "block read",
                x,
                z,
                chunk -> {
                    // The plain map: LevelChunk#getBlockEntity may create the entity.
                    var entity = chunk.getBlockEntities().get(pos);
                    if (entity == null && chunk.getBlockState(pos).hasBlockEntity()) {
                        // A racy miss must not read as "cannot hold loot": ask the server thread.
                        throw new IllegalStateException("Block entity not visible");
                    }
                    return lootOf(entity);
                },
                () -> lootOf(current.getBlockEntity(pos)));
    }

    @Override
    public Optional<byte[]> blockEntityData(int x, int y, int z) {
        bridge.requireMainThread("block entity data");
        ServerLevel current = level;
        if (current == null) {
            return Optional.empty();
        }
        return BlockEntityTypedData.read(current, current.getBlockEntity(new BlockPos(x, y, z)));
    }

    @Override
    public boolean setBlockEntityData(int x, int y, int z, String type, byte[] nbt) {
        bridge.requireMainThread("block entity data");
        ServerLevel current = level;
        return BlockEntityTypedData.write(current, new BlockPos(x, y, z), type, nbt);
    }

    @Override
    public Optional<byte[]> blockPersistentData(int x, int y, int z) {
        ServerLevel current = level;
        if (current == null) {
            return Optional.empty();
        }
        BlockPos pos = new BlockPos(x, y, z);
        return read(
                "block read",
                x,
                z,
                chunk -> {
                    // As blockLoot: the plain map, and a racy miss asks the server thread.
                    var entity = chunk.getBlockEntities().get(pos);
                    if (entity == null && chunk.getBlockState(pos).hasBlockEntity()) {
                        throw new IllegalStateException("Block entity not visible");
                    }
                    return Optional.ofNullable(entity).map(BlockEntityPluginData::read);
                },
                () ->
                        Optional.ofNullable(current.getBlockEntity(pos))
                                .map(BlockEntityPluginData::read));
    }

    @Override
    public boolean setBlockPersistentData(int x, int y, int z, byte[] nbt) {
        bridge.requireMainThread("block entity persistent data");
        // Parsed before the block entity is looked up: bad bytes are refused wherever they go.
        CompoundTag values = BlockEntityPluginData.parse(nbt);
        ServerLevel current = level;
        if (current == null) {
            return false;
        }
        BlockPos pos = new BlockPos(x, y, z);
        var entity = current.getBlockEntity(pos);
        if (entity == null) {
            return false;
        }
        if (BlockEntityPluginData.replace(entity, values)) {
            // Only the chunk is marked: no comparator update and no mod's setChanged override.
            current.blockEntityChanged(pos);
        }
        return true;
    }

    /** Reads the two fields only: going through the inventory would roll the loot. */
    private static Optional<BlockLoot> lootOf(
            net.minecraft.world.level.block.entity.BlockEntity entity) {
        if (!(entity instanceof net.minecraft.world.RandomizableContainer container)) {
            return Optional.empty();
        }
        var table = container.getLootTable();
        return Optional.of(
                table == null
                        ? new BlockLoot(null, 0)
                        : new BlockLoot(table.location().toString(), container.getLootTableSeed()));
    }

    /**
     * The stored biome of a loaded chunk, otherwise the generator's. Deliberately not {@code
     * Level#getNoiseBiome}: that asks the chunk source for a chunk at the BIOMES status, which can
     * schedule generation and wait for it.
     */
    @Override
    public String biome(int x, int y, int z) {
        ServerLevel current = level;
        if (current == null) {
            return "minecraft:plains";
        }
        int quartX = x >> 2;
        int quartY = y >> 2;
        int quartZ = z >> 2;
        LevelChunk chunk =
                server.isSameThread() ? loadedNow(current, x >> 4, z >> 4) : publishedChunk(x, z);
        if (chunk != null) {
            for (int attempt = 0; attempt < 2; attempt++) {
                try {
                    return bridge.biomeKey(chunk.getNoiseBiome(quartX, quartY, quartZ));
                } catch (RuntimeException torn) {
                    // A racy read of a section whose biomes are being replaced: look again.
                }
            }
        }
        return bridge.biomeKey(current.getUncachedNoiseBiome(quartX, quartY, quartZ));
    }

    @Override
    public boolean hasBlockEntity(int x, int y, int z) {
        ServerLevel current = level;
        if (current == null) {
            return false;
        }
        BlockPos pos = new BlockPos(x, y, z);
        return read(
                "block read",
                x,
                z,
                chunk ->
                        chunk.getBlockEntity(
                                        pos,
                                        net.minecraft.world.level.chunk.LevelChunk
                                                .EntityCreationType.CHECK)
                                != null,
                () ->
                        current.getBlockState(pos).hasBlockEntity()
                                && current.getBlockEntity(pos) != null);
    }

    @Override
    public int light(int x, int y, int z, dev.brms.eris.bridge.LightKind kind) {
        ServerLevel current = level;
        BlockPos pos = new BlockPos(x, y, z);
        if (current == null || loadedChunk(current, pos) == null) {
            return 0;
        }
        // Racy read of a loaded chunk, as Paper's (unguarded) light reads are.
        return switch (kind) {
            case BLOCK -> current.getBrightness(net.minecraft.world.level.LightLayer.BLOCK, pos);
            case SKY -> current.getBrightness(net.minecraft.world.level.LightLayer.SKY, pos);
            case COMBINED -> current.getMaxLocalRawBrightness(pos);
        };
    }

    private LevelChunk loadedChunk(ServerLevel current, BlockPos pos) {
        return current.getChunkSource().getChunkNow(pos.getX() >> 4, pos.getZ() >> 4);
    }

    @Override
    public Optional<dev.brms.eris.bridge.InventoryBridge> blockInventory(
            int x, int y, int z, boolean combined) {
        ServerLevel current = level;
        if (current == null) {
            return Optional.empty();
        }
        BlockPos pos = new BlockPos(x, y, z);
        LevelChunk chunk = loadedChunk(current, pos);
        if (chunk == null) {
            return Optional.empty();
        }
        var state = chunk.getBlockState(pos);
        net.minecraft.world.Container container = null;
        if (combined
                && state.getBlock() instanceof net.minecraft.world.level.block.ChestBlock chest) {
            container =
                    net.minecraft.world.level.block.ChestBlock.getContainer(
                            chest, state, current, pos, true);
        } else if (chunk.getBlockEntity(pos, LevelChunk.EntityCreationType.CHECK)
                instanceof net.minecraft.world.Container found) {
            container = found;
        }
        if (container == null) {
            return Optional.empty();
        }
        return Optional.of(
                McInventory.ofBlock(bridge, container, new LocationRecord(key, x, y, z, 0, 0)));
    }

    @Override
    public boolean setBlockState(int x, int y, int z, String state, boolean physics) {
        bridge.requireMainThread("block change");
        ServerLevel current = level;
        if (current == null) {
            return false;
        }
        var parsed = bridge.mcBlocks().state(state);
        if (parsed.isEmpty()) {
            return false;
        }
        BlockPos pos = new BlockPos(x, y, z);
        if (current.isOutsideBuildHeight(pos)) {
            return false;
        }
        net.minecraft.world.level.block.state.BlockState next = parsed.get();
        net.minecraft.world.level.block.state.BlockState old = current.getBlockState(pos);
        // The guard of Paper's CraftBlock.setTypeAndData (build 133): a block entity of another
        // block never lingers under the new block. Only for vanilla blocks: a mod's block runs its
        // own cleanup (onRemove: network detach, multiblock notify) with its block entity still in
        // place, and the game removes the entity right after (ADR-022, mod stability first).
        if (old.hasBlockEntity()
                && next.getBlock() != old.getBlock()
                && "minecraft"
                        .equals(
                                net.minecraft.core.registries.BuiltInRegistries.BLOCK
                                        .getKey(old.getBlock())
                                        .getNamespace())) {
            current.removeBlockEntity(pos);
        } else if (old.hasBlockEntity()
                && next.getBlock() != old.getBlock()
                && current.getBlockEntity(pos) instanceof net.minecraft.world.Clearable clearable) {
            // As /setblock: a mod's container is emptied first so a replace does not spill it. A
            // mod that drops its contents in onRemove still does (documented in ADR-022).
            clearable.clearContent();
        }
        if (physics) {
            return current.setBlock(pos, next, 3);
        }
        boolean changed = current.setBlock(pos, next, 1042);
        if (changed) {
            current.sendBlockUpdated(pos, old, next, 3);
        }
        return changed;
    }

    // The one block break in progress that must not drop experience (server thread only).
    private static ServerLevel noExperienceLevel;
    private static BlockPos noExperienceAt;
    private static boolean experienceGuardInstalled;

    /**
     * Installed on the first break that asks for no experience: sets the experience of that one
     * drop event to zero, last of all listeners, so nothing a mod adds survives the caller's wish.
     */
    private static void installExperienceGuard() {
        if (!experienceGuardInstalled) {
            experienceGuardInstalled = true;
            net.neoforged.neoforge.common.NeoForge.EVENT_BUS.addListener(
                    net.neoforged.bus.api.EventPriority.LOWEST,
                    (net.neoforged.neoforge.event.level.BlockDropsEvent event) -> {
                        if (noExperienceAt != null
                                && event.getLevel() == noExperienceLevel
                                && event.getPos().equals(noExperienceAt)) {
                            event.setDroppedExperience(0);
                        }
                    });
        }
    }

    /**
     * The chunk when the game has it loaded, asked on the server thread. It never loads, generates
     * or waits: a chunk that only has a ticket and is still loading or generating answers {@code
     * null}. A chunk that reached FULL this tick is not in the game's visible map yet and comes
     * from the loaded set.
     */
    LevelChunk loadedNow(ServerLevel current, int chunkX, int chunkZ) {
        LevelChunk chunk = current.getChunkSource().getChunkNow(chunkX, chunkZ);
        return chunk != null
                ? chunk
                : loadedChunks.get(net.minecraft.world.level.ChunkPos.asLong(chunkX, chunkZ));
    }

    /** See {@link ChunkBridge#capture}. The copy is always made on the server thread. */
    Optional<ChunkCapture> capture(
            int chunkX, int chunkZ, boolean heightMap, boolean biomes, boolean light) {
        ServerLevel current = level;
        if (current == null || bridge.isStopping()) {
            return Optional.empty();
        }
        if (server.isSameThread()) {
            LevelChunk chunk = loadedNow(current, chunkX, chunkZ);
            if (chunk == null) {
                ChunkAccess loaded = bridge.chunkLoads().loadNow(this, chunkX, chunkZ, false);
                chunk = loaded instanceof LevelChunk full ? full : null;
            }
            return chunk == null
                    ? Optional.empty()
                    : Optional.of(
                            McChunkCapture.of(bridge, current, chunk, heightMap, biomes, light));
        }
        bridge.asyncReads().warnSnapshotOnce();
        return bridge.asyncReads()
                .hopAsync(
                        () -> captureOnServerThread(chunkX, chunkZ, heightMap, biomes, light),
                        Optional::empty);
    }

    /** The server-thread half of an off-thread capture; a missing chunk loads without blocking. */
    private CompletableFuture<Optional<ChunkCapture>> captureOnServerThread(
            int chunkX, int chunkZ, boolean heightMap, boolean biomes, boolean light) {
        ServerLevel current = level;
        if (current == null || bridge.isStopping()) {
            return CompletableFuture.completedFuture(Optional.empty());
        }
        LevelChunk now = loadedNow(current, chunkX, chunkZ);
        if (now != null) {
            return CompletableFuture.completedFuture(
                    Optional.of(McChunkCapture.of(bridge, current, now, heightMap, biomes, light)));
        }
        return bridge.chunkLoads()
                .load(this, chunkX, chunkZ, false, false)
                .thenApply(found -> {
                    // A server that stopped runs queued work inline, on whatever thread.
                    if (found.isEmpty()
                            || !server.isSameThread()
                            || level != current
                            || bridge.isStopping()) {
                        return Optional.empty();
                    }
                    LevelChunk chunk = loadedNow(current, chunkX, chunkZ);
                    if (chunk == null) {
                        // The load says it exists, so this cannot generate it.
                        chunk = current.getChunk(chunkX, chunkZ);
                    }
                    return Optional.of(
                            McChunkCapture.of(bridge, current, chunk, heightMap, biomes, light));
                });
    }

    /** The positions of the block entities of a chunk; see {@link ChunkBridge#blockEntities}. */
    List<dev.brms.eris.bridge.BlockCoord> blockEntityPositions(int chunkX, int chunkZ) {
        ServerLevel current = level;
        if (current == null) {
            return List.of();
        }
        java.util.function.Function<LevelChunk, List<dev.brms.eris.bridge.BlockCoord>> copy =
                chunk -> {
                    List<dev.brms.eris.bridge.BlockCoord> positions = new ArrayList<>();
                    for (BlockPos pos : new ArrayList<>(chunk.getBlockEntities().keySet())) {
                        positions.add(
                                new dev.brms.eris.bridge.BlockCoord(
                                        pos.getX(), pos.getY(), pos.getZ()));
                    }
                    return positions;
                };
        java.util.function.Supplier<List<dev.brms.eris.bridge.BlockCoord>> onServerThread =
                () -> {
                    LevelChunk chunk = current.getChunkSource().getChunkNow(chunkX, chunkZ);
                    return chunk == null ? List.of() : copy.apply(chunk);
                };
        if (server.isSameThread()) {
            return onServerThread.get();
        }
        // The block entity map is a plain HashMap: a copy taken while the server thread resizes
        // it can silently miss entries, so off the server thread the read always takes the
        // hop (ADR-022) instead of the racy copy used for single block reads.
        bridge.asyncReads().warnOnce("tile entity read");
        return bridge.asyncReads().hop(onServerThread);
    }

    @Override
    public boolean breakNaturally(
            int x,
            int y,
            int z,
            dev.brms.eris.bridge.ItemSnapshot tool,
            boolean triggerEffect,
            boolean dropExperience) {
        bridge.requireMainThread("block break");
        ServerLevel current = level;
        if (current == null) {
            return false;
        }
        BlockPos pos = new BlockPos(x, y, z);
        if (current.isOutsideBuildHeight(pos)) {
            return false;
        }
        net.minecraft.world.level.block.state.BlockState state = current.getBlockState(pos);
        if (state.isAir()) {
            return false;
        }
        net.minecraft.world.item.ItemStack stack =
                tool == null
                        ? net.minecraft.world.item.ItemStack.EMPTY
                        : (net.minecraft.world.item.ItemStack) bridge.items().nativeHandle(tool);
        // "Regardless of the tool" skips the correct-tool rule; with a tool the rule applies, as
        // for a player (ServerPlayer#hasCorrectToolForDrops).
        boolean drops =
                tool == null
                        || !state.requiresCorrectToolForDrops()
                        || stack.isCorrectToolForDrops(state);
        var entity = current.getBlockEntity(pos);
        if (drops) {
            // One drop path, the game's own: the loot table with the block entity, the
            // NeoForge BlockDropsEvent mods listen to (it also carries the experience), and the
            // block's spawnAfterBreak. The block is removed afterwards, so its block entity is
            // still there while the loot rolls.
            // Saved and restored, so a nested break (a drop handler that breaks another block)
            // leaves the outer break's setting intact.
            ServerLevel outerLevel = noExperienceLevel;
            BlockPos outerAt = noExperienceAt;
            if (!dropExperience) {
                installExperienceGuard();
                noExperienceLevel = current;
                noExperienceAt = pos;
            } else {
                noExperienceLevel = null;
                noExperienceAt = null;
            }
            try {
                net.minecraft.world.level.block.Block.dropResources(
                        state, current, pos, entity, null, stack);
            } finally {
                noExperienceLevel = outerLevel;
                noExperienceAt = outerAt;
            }
        }
        // The rest of ServerLevel#destroyBlock: the effect (not for fire), the block gone with its
        // fluid left behind, and the game event vibration sensors listen to.
        if (triggerEffect
                && !(state.getBlock() instanceof net.minecraft.world.level.block.BaseFireBlock)) {
            current.levelEvent(2001, pos, net.minecraft.world.level.block.Block.getId(state));
        }
        boolean removed = current.setBlock(pos, current.getFluidState(pos).createLegacyBlock(), 3);
        if (removed) {
            current.gameEvent(
                    net.minecraft.world.level.gameevent.GameEvent.BLOCK_DESTROY,
                    pos,
                    net.minecraft.world.level.gameevent.GameEvent.Context.of(null, state));
        }
        // Paper (build 133, javap of CraftBlock#breakNaturally): true only when the block was
        // removed and the drop path ran.
        return removed && drops;
    }

    @Override
    public int highestBlockY(int x, int z, String heightMap) {
        ServerLevel current = level;
        if (current == null) {
            return minHeight - 1;
        }
        net.minecraft.world.level.levelgen.Heightmap.Types type =
                net.minecraft.world.level.levelgen.Heightmap.Types.valueOf(heightMap);
        return read(
                "block read",
                x,
                z,
                chunk -> chunk.getHeight(type, x & 15, z & 15),
                () -> current.getChunk(x >> 4, z >> 4).getHeight(type, x & 15, z & 15));
    }

    @Override
    public boolean isChunkGenerated(int chunkX, int chunkZ) {
        bridge.requireMainThread("chunk generated check");
        return isChunkLoaded(chunkX, chunkZ) || chunk(chunkX, chunkZ, false).isPresent();
    }

    @Override
    public dev.brms.eris.bridge.WorldBorderBridge border() {
        McBorder existing = border;
        if (existing == null) {
            existing = border = new McBorder(bridge, this);
        }
        return existing;
    }

    private net.minecraft.world.level.storage.ServerLevelData levelData() {
        ServerLevel current = level;
        return current != null
                        && current.getLevelData()
                                instanceof net.minecraft.world.level.storage.ServerLevelData data
                ? data
                : null;
    }

    @Override
    public void setRainTime(int ticks) {
        bridge.requireMainThread("world weather");
        var data = levelData();
        if (data != null) {
            data.setRainTime(ticks);
        }
    }

    @Override
    public void setThunderTime(int ticks) {
        bridge.requireMainThread("world weather");
        var data = levelData();
        if (data != null) {
            data.setThunderTime(ticks);
        }
    }

    @Override
    public int rainTime() {
        var data = levelData();
        return data == null ? 0 : data.getRainTime();
    }

    @Override
    public int thunderTime() {
        var data = levelData();
        return data == null ? 0 : data.getThunderTime();
    }

    // --- ADR-051 -------------------------------------------------------------------------------

    // A section key holds 22 bits of the section's X and the game searches 2 blocks further on each
    // side: past these bounds it throws or wraps around. Y and Z are limited too, because
    // Mth#floor of a huge negative number overflows to a positive one.
    private static final double MIN_SEARCH_X = -(1 << 25) + 2;
    private static final double MAX_SEARCH_X = Math.nextDown((double) ((1 << 25) - 16 - 2));
    private static final double SEARCH_LIMIT = 1 << 30;

    @Override
    public List<EntityBridge> entitiesIntersecting(Vec3d min, Vec3d max) {
        bridge.requireMainThread("entity search");
        ServerLevel current = level;
        if (current == null) {
            return List.of();
        }
        AABB area = searchArea(min, max);
        List<EntityBridge> result = new ArrayList<>();
        for (Entity found :
                current.getEntities(
                        (Entity) null, area, entity -> !(entity instanceof PartEntity<?>))) {
            result.add(bridge.entity(found));
        }
        return result;
    }

    /** The box the game can search. No entity can be past the bounds, so the answer is the same. */
    static AABB searchArea(Vec3d min, Vec3d max) {
        return new AABB(
                Math.clamp(min.x(), MIN_SEARCH_X, MAX_SEARCH_X),
                Math.clamp(min.y(), -SEARCH_LIMIT, SEARCH_LIMIT),
                Math.clamp(min.z(), -SEARCH_LIMIT, SEARCH_LIMIT),
                Math.clamp(max.x(), MIN_SEARCH_X, MAX_SEARCH_X),
                Math.clamp(max.y(), -SEARCH_LIMIT, SEARCH_LIMIT),
                Math.clamp(max.z(), -SEARCH_LIMIT, SEARCH_LIMIT));
    }

    @Override
    public boolean setBlockLoot(int x, int y, int z, BlockLoot loot) {
        bridge.requireMainThread("block loot");
        var table = McEntity.lootTableKey(loot.table());
        ServerLevel current = level;
        if (current == null
                || !(current.getBlockEntity(new BlockPos(x, y, z))
                        instanceof net.minecraft.world.RandomizableContainer container)) {
            return false;
        }
        // isEmpty() rolls a pending table, so it is only asked when there is none.
        if (table != null && container.getLootTable() == null && !container.isEmpty()) {
            return false;
        }
        container.setLootTable(table);
        container.setLootTableSeed(loot.seed());
        container.setChanged();
        return true;
    }

    @Override
    public Optional<EntityBridge> createEntity(
            LocationRecord at, String entityTypeKey, boolean finalizeSpawn) {
        bridge.requireMainThread("entity spawn");
        Entity entity = create(at, entityTypeKey, finalizeSpawn);
        if (entity == null) {
            return Optional.empty();
        }
        EntityBridge created = bridge.entity(entity);
        ((McEntity) created).hold(entity);
        return Optional.of(created);
    }

    @Override
    public boolean addEntity(EntityBridge entity) {
        bridge.requireMainThread("entity add");
        if (!(entity instanceof McEntity wrapper)) {
            throw new IllegalArgumentException("Not a platform entity: " + entity);
        }
        ServerLevel current = level;
        Entity added = wrapper.live();
        if (current == null || added == null || added.isRemoved()) {
            return false;
        }
        if (added.isAddedToLevel() || added.level() != current) {
            throw new IllegalArgumentException(
                    "Entity is already in a world or was created for another one: " + added);
        }
        LightningMixinSupport.note(added, LightningStrike.Cause.CUSTOM);
        // Not addFreshEntityWithPassengers: a rider already in the world would join a second time.
        current.addFreshEntity(added);
        if (!added.isAddedToLevel()) {
            return false; // a refused root keeps its riders out too
        }
        wrapper.release();
        // Listed only now: a mod may mount a rider while the root joins.
        for (Entity rider : added.getSelfAndPassengers().toList()) {
            if (!rider.isAddedToLevel() && !rider.isRemoved()) {
                current.addFreshEntity(rider);
            }
        }
        // A listener of a rider's join may have removed the root again.
        return added.isAddedToLevel();
    }

    /** A new entity of this world, not added; {@code null} when it cannot be made. */
    @SuppressWarnings("deprecation") // Mob#finalizeSpawn: the spawn path Paper uses
    private Entity create(LocationRecord at, String entityTypeKey, boolean finalizeSpawn) {
        ServerLevel current = level;
        var id = net.minecraft.resources.ResourceLocation.tryParse(entityTypeKey);
        if (current == null || id == null) {
            return null;
        }
        var type = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE.getOptional(id);
        if (type.isEmpty()
                || type.get() == net.minecraft.world.entity.EntityType.PLAYER
                || !type.get().canSummon()) {
            return null;
        }
        // A hanging entity takes its position and facing from its support, not the location.
        Entity entity = McHanging.create(current, type.get(), at.x(), at.y(), at.z());
        if (entity == null) {
            entity = type.get().create(current);
            if (entity == null) {
                return null;
            }
            entity.moveTo(at.x(), at.y(), at.z(), at.yaw(), at.pitch());
        }
        if (finalizeSpawn && entity instanceof net.minecraft.world.entity.Mob mob) {
            mob.finalizeSpawn(
                    current,
                    current.getCurrentDifficultyAt(entity.blockPosition()),
                    net.minecraft.world.entity.MobSpawnType.COMMAND,
                    null);
        }
        return entity;
    }

    @Override
    public Optional<EntityBridge> spawnEntity(LocationRecord at, String entityTypeKey) {
        bridge.requireMainThread("entity spawn");
        ServerLevel current = level;
        Entity entity = create(at, entityTypeKey, true);
        if (entity == null) {
            return Optional.empty();
        }
        LightningMixinSupport.note(entity, LightningStrike.Cause.CUSTOM);
        current.addFreshEntityWithPassengers(entity);
        // addFreshEntityWithPassengers is void: a mod that cancelled the join leaves it removed.
        return entity.isRemoved() ? Optional.empty() : Optional.of(bridge.entity(entity));
    }

    @Override
    public Optional<EntityBridge> strikeLightning(LocationRecord at, boolean effectOnly) {
        bridge.requireMainThread("lightning strike");
        ServerLevel current = level;
        if (current == null) {
            return Optional.empty();
        }
        var bolt = net.minecraft.world.entity.EntityType.LIGHTNING_BOLT.create(current);
        if (bolt == null) {
            return Optional.empty();
        }
        bolt.moveTo(at.x(), at.y(), at.z());
        bolt.setVisualOnly(effectOnly);
        if (effectOnly) {
            EFFECT_BOLTS.add(bolt);
        }
        LightningMixinSupport.note(bolt, LightningStrike.Cause.CUSTOM);
        current.addFreshEntity(bolt);
        // Also when refused, as Paper: the plugin gets a bolt that is not in the world.
        return Optional.of(bridge.entity(bolt));
    }

    /** Whether {@code bolt} was made by {@link #strikeLightning} as an effect only. */
    static boolean isEffectBolt(LightningBolt bolt) {
        return EFFECT_BOLTS.contains(bolt);
    }

    @Override
    public boolean explode(
            LocationRecord at,
            float power,
            boolean fire,
            boolean breakBlocks,
            EntityBridge source) {
        bridge.requireMainThread("explosion");
        ServerLevel current = level;
        if (current == null) {
            return false;
        }
        Entity sourceEntity = null;
        if (source != null && source.nativeHandle() instanceof Entity found) {
            sourceEntity = found;
        }
        net.minecraft.world.level.Level.ExplosionInteraction interaction =
                !breakBlocks
                        ? net.minecraft.world.level.Level.ExplosionInteraction.NONE
                        // Paper's STANDARD always destroys; vanilla's nearest is TNT, which
                        // destroys
                        // without decay unless the tnt_explosion_drop_decay rule is on.
                        : net.minecraft.world.level.Level.ExplosionInteraction.TNT;
        current.explode(sourceEntity, at.x(), at.y(), at.z(), power, fire, interaction);
        return true;
    }

    @Override
    public Object nativeHandle() {
        return level;
    }

    // --- ADR-055: biomes, power, game rules, folder ----------------------------------------

    @Override
    public java.nio.file.Path folder() {
        return folder;
    }

    @Override
    public boolean setBiome(int x, int y, int z, String biomeKey) {
        bridge.requireMainThread("biome change");
        var biome = McWorldWrites.biome(server, biomeKey);
        ServerLevel current = level;
        if (current == null) {
            return false;
        }
        LevelChunk chunk = loadedNow(current, x >> 4, z >> 4);
        return chunk != null
                && McWorldWrites.setBiome(
                        chunk, x, Math.clamp(y, minHeight, maxHeight - 1), z, biome);
    }

    @Override
    public boolean refreshChunk(int chunkX, int chunkZ) {
        bridge.requireMainThread("chunk refresh");
        ServerLevel current = level;
        return current != null && McWorldWrites.refresh(current, chunkX, chunkZ);
    }

    @Override
    public boolean setGameRule(String ruleName, String value) {
        bridge.requireMainThread("game rule change");
        ServerLevel current = level;
        GameRules.Key<?> ruleKey = current == null ? null : ruleKey(ruleName);
        if (ruleKey == null) {
            return false;
        }
        GameRules.Value<?> rule = current.getGameRules().getRule(ruleKey);
        if (rule instanceof GameRules.BooleanValue || rule instanceof GameRules.IntegerValue) {
            // ADR-070: WorldGameRuleChangeEvent, with no sender for a plugin's own write.
            GameRuleChange change =
                    bridge.worldHooksImpl().askRule(this, Optional.empty(), ruleName, value);
            if (change != null) {
                if (change.cancelled()) {
                    return false;
                }
                value = change.value();
            }
        }
        return McWorldWrites.setGameRule(server, current, ruleKey, value);
    }

    @Override
    public int signal(int x, int y, int z, dev.brms.eris.bridge.BlockSide side) {
        bridge.requireMainThread("redstone read");
        ServerLevel current = level;
        return current == null
                ? 0
                : current.getSignal(new BlockPos(x, y, z), McWorldWrites.direction(side));
    }

    @Override
    public int directSignalTo(int x, int y, int z) {
        bridge.requireMainThread("redstone read");
        ServerLevel current = level;
        return current == null ? 0 : current.getDirectSignalTo(new BlockPos(x, y, z));
    }

    @Override
    public boolean hasNeighborSignal(int x, int y, int z) {
        bridge.requireMainThread("redstone read");
        ServerLevel current = level;
        return current != null && current.hasNeighborSignal(new BlockPos(x, y, z));
    }

    @Override
    public String toString() {
        return "McWorld[" + key + " as " + name + "]";
    }
}
