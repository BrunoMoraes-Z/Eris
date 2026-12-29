// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import com.google.common.collect.ImmutableList;
import dev.brms.eris.mc1211.platform.WorldEventMixinSupport;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.network.protocol.game.ClientboundSetDefaultSpawnPositionPacket;
import net.minecraft.network.protocol.game.DebugPackets;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.TicketType;
import net.minecraft.server.level.progress.ChunkProgressListener;
import net.minecraft.util.ProgressListener;
import net.minecraft.util.Unit;
import net.minecraft.world.entity.ai.village.poi.PoiType;
import net.minecraft.world.entity.ai.village.poi.PoiTypes;
import net.minecraft.world.entity.npc.CatSpawner;
import net.minecraft.world.entity.npc.WanderingTraderSpawner;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.CustomSpawner;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.biome.BiomeManager;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.PatrolSpawner;
import net.minecraft.world.level.levelgen.PhantomSpawner;
import net.minecraft.world.level.levelgen.WorldOptions;

/**
 * The level of a world a plugin created (ADR-068 section 1). It is in the server's map of levels
 * and in no registry, has its own seed, level data and folder, and saves its own {@code level.dat}.
 * Server thread only.
 */
public final class RuntimeLevel extends ServerLevel {

    private static final ChunkProgressListener NO_PROGRESS =
            new ChunkProgressListener() {
                @Override
                public void updateSpawnPos(ChunkPos center) {}

                @Override
                public void onStatusChange(
                        ChunkPos pos,
                        @Nullable net.minecraft.world.level.chunk.status.ChunkStatus status) {}

                @Override
                public void start() {}

                @Override
                public void stop() {}
            };

    private final PluginWorld world;
    private int spawnTicketRadius;
    private boolean creating = true;
    private boolean closing;
    private boolean unloading;
    private volatile boolean released;

    // The server's executor, as the game passes it for its own levels (ADR-059 access transformer).
    RuntimeLevel(MinecraftServer server, PluginWorld world) {
        super(
                server,
                server.executor,
                world.access(),
                world.data(),
                world.key(),
                world.stem(),
                NO_PROGRESS,
                false,
                BiomeManager.obfuscateSeed(world.data().worldOptions().seed()),
                spawners(world),
                true,
                server.overworld().getRandomSequences());
        this.world = world;
    }

    /** The overworld's spawners for a normal world, none for a nether or an end, as on Paper. */
    private static List<CustomSpawner> spawners(PluginWorld world) {
        return switch (world.environment()) {
            case NORMAL ->
                    ImmutableList.of(
                            new PhantomSpawner(),
                            new PatrolSpawner(),
                            new CatSpawner(),
                            new net.minecraft.world.entity.ai.village.VillageSiege(),
                            new WanderingTraderSpawner(world.data()));
            default -> ImmutableList.of();
        };
    }

    // Read by the superclass constructor: from the level data, never from a field of this class.
    private RuntimeLevelData ownData() {
        return (RuntimeLevelData) getLevelData();
    }

    /** The seed, structures flag and bonus chest of this world. */
    public WorldOptions worldOptions() {
        return ownData().worldOptions();
    }

    @Override
    public long getSeed() {
        return worldOptions().seed();
    }

    @Override
    public boolean isFlat() {
        return ownData().isFlat();
    }

    /** Where the world's files are: {@code <container>/<name>}. */
    public Path folder() {
        return world.access().folder();
    }

    public String worldName() {
        return ownData().getLevelName();
    }

    /** Whether {@link RuntimeLevels#create} has not finished with it. */
    /** Whether the level is being taken out of the server: nothing may hold its chunks any more. */
    public boolean unloading() {
        return unloading;
    }

    void startUnloading() {
        unloading = true;
    }

    public boolean creating() {
        return creating;
    }

    void created() {
        creating = false;
    }

    PluginWorld world() {
        return world;
    }

    /** Also writes the world's {@code level.dat}: the server's own saves need no other code. */
    @Override
    public void save(@Nullable ProgressListener progress, boolean flush, boolean skipSave) {
        super.save(progress, flush, skipSave);
        if (!skipSave) {
            saveLevelDat();
        }
    }

    boolean saveLevelDat() {
        ownData().setWorldBorder(getWorldBorder().createSettings());
        return world.save();
    }

    /** Also releases the folder and its lock, even when closing the level fails. */
    @Override
    public void close() throws IOException {
        if (closing) {
            return;
        }
        closing = true;
        try {
            super.close();
        } finally {
            released = true;
            world.close();
        }
    }

    /** Own spawn, own ticket and own players only: the game tells every player of the server. */
    @Override
    public void setDefaultSpawnPos(BlockPos pos, float angle) {
        BlockPos previous = levelData.getSpawnPos();
        float previousAngle = levelData.getSpawnAngle();
        if (!previous.equals(pos) || previousAngle != angle) {
            levelData.setSpawn(pos, angle);
            // ADR-070: this override replaces the method the spawn Mixin wraps.
            WorldEventMixinSupport.Handler handler = WorldEventMixinSupport.handler();
            if (handler != null) {
                handler.spawnChanged(this, previous, previousAngle);
            }
            var packet = new ClientboundSetDefaultSpawnPositionPacket(pos, angle);
            for (ServerPlayer player : players()) {
                player.connection.send(packet);
            }
        }
        if (spawnTicketRadius > 1) {
            getChunkSource()
                    .removeRegionTicket(
                            TicketType.START,
                            new ChunkPos(previous),
                            spawnTicketRadius,
                            Unit.INSTANCE);
        }
        int radius = getGameRules().getInt(GameRules.RULE_SPAWN_CHUNK_RADIUS) + 1;
        if (radius > 1) {
            getChunkSource()
                    .addRegionTicket(TicketType.START, new ChunkPos(pos), radius, Unit.INSTANCE);
        }
        spawnTicketRadius = radius;
    }

    /**
     * Off the server thread the game queues a point of interest update, which would run after the
     * level is closed and wait for a chunk for ever (ADR-059). The queued task does nothing then.
     */
    @Override
    public void onBlockStateChange(BlockPos pos, BlockState before, BlockState after) {
        if (getServer().isSameThread()) {
            super.onBlockStateChange(pos, before, after);
            return;
        }
        Optional<Holder<PoiType>> old = PoiTypes.forState(before);
        Optional<Holder<PoiType>> now = PoiTypes.forState(after);
        if (old.equals(now)) {
            return;
        }
        BlockPos at = pos.immutable();
        old.ifPresent(type ->
                getServer()
                        .execute(() -> {
                            if (!released) {
                                getPoiManager().remove(at);
                                DebugPackets.sendPoiRemovedPacket(this, at);
                            }
                        }));
        now.ifPresent(type ->
                getServer()
                        .execute(() -> {
                            if (!released) {
                                getPoiManager().add(at, type);
                                DebugPackets.sendPoiAddedPacket(this, at);
                            }
                        }));
    }
}
