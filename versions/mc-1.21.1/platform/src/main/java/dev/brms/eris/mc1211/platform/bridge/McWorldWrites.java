// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BlockSide;
import java.nio.file.Path;
import java.util.List;
import net.minecraft.core.Direction;
import net.minecraft.core.Holder;
import net.minecraft.core.QuartPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.game.ClientboundLevelChunkWithLightPacket;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ChunkMap;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.biome.Biome;
import net.minecraft.world.level.biome.Climate;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.dimension.DimensionType;
import net.neoforged.neoforge.event.EventHooks;

/** The world writes of ADR-055, apart from {@link McWorld}. Server thread only. */
final class McWorldWrites {

    private McWorldWrites() {}

    /** The folder of a dimension inside the level folder, absolute and normalised. */
    static Path folderOf(ResourceKey<Level> dimension, Path levelDir) {
        return DimensionType.getStorageFolder(dimension, levelDir).toAbsolutePath().normalize();
    }

    static Direction direction(BlockSide side) {
        return Direction.from3DDataValue(side.ordinal());
    }

    /** The registry's holder for a biome key; unknown and malformed keys are refused. */
    static Holder<Biome> biome(MinecraftServer server, String biomeKey) {
        ResourceLocation id = ResourceLocation.tryParse(biomeKey);
        if (id != null) {
            var found =
                    server.registryAccess()
                            .registryOrThrow(Registries.BIOME)
                            .getHolder(ResourceKey.create(Registries.BIOME, id));
            if (found.isPresent()) {
                return found.get();
            }
        }
        throw new IllegalArgumentException("Unknown biome: " + biomeKey);
    }

    /**
     * Replaces one 4x4x4 cell. The section publishes a new biome container, so the racy reads of
     * {@link McWorld#biome} stay safe; the other 63 cells are copied from the old one.
     */
    static boolean setBiome(LevelChunk chunk, int x, int y, int z, Holder<Biome> biome) {
        int sectionIndex = chunk.getSectionIndex(y);
        LevelChunkSection section = chunk.getSection(sectionIndex);
        int quartX = QuartPos.fromBlock(x);
        int quartY = QuartPos.fromBlock(y);
        int quartZ = QuartPos.fromBlock(z);
        if (section.getNoiseBiome(quartX & 3, quartY & 3, quartZ & 3).equals(biome)) {
            return false;
        }
        int sectionY = chunk.getSectionYFromSectionIndex(sectionIndex);
        // The resolver is asked with absolute quart coordinates.
        section.fillBiomesFromNoise(
                (cellX, cellY, cellZ, sampler) ->
                        cellX == quartX && cellY == quartY && cellZ == quartZ
                                ? biome
                                : section.getNoiseBiome(cellX & 3, cellY & 3, cellZ & 3),
                Climate.empty(),
                QuartPos.fromSection(chunk.getPos().x),
                QuartPos.fromSection(sectionY),
                QuartPos.fromSection(chunk.getPos().z));
        chunk.setUnsaved(true);
        return true;
    }

    /**
     * Sends a chunk as {@code PlayerChunkSender#sendChunk} does: with the light data of NeoForge's
     * auxiliary light manager and its {@code ChunkWatchEvent.Sent}, which mods use to sync theirs.
     */
    static boolean refresh(ServerLevel level, int chunkX, int chunkZ) {
        ChunkMap chunks = level.getChunkSource().chunkMap;
        LevelChunk chunk = chunks.getChunkToSend(ChunkPos.asLong(chunkX, chunkZ));
        if (chunk == null) {
            return false;
        }
        List<ServerPlayer> receivers = chunks.getPlayers(chunk.getPos(), false);
        if (receivers.isEmpty()) {
            return true;
        }
        Packet<?> packet =
                chunk.getAuxLightManager(chunk.getPos())
                        .sendLightDataTo(
                                new ClientboundLevelChunkWithLightPacket(
                                        chunk, level.getLightEngine(), null, null));
        for (ServerPlayer player : receivers) {
            player.connection.send(packet);
            EventHooks.fireChunkSent(player, chunk, level);
        }
        return true;
    }

    /**
     * Writes a boolean or integer rule with the game's own setters, which run the change callback.
     * An integer is tried on a scratch rule first, which knows the range of the real one.
     */
    static boolean setGameRule(
            MinecraftServer server, ServerLevel level, GameRules.Key<?> key, String value) {
        GameRules.Value<?> rule = level.getGameRules().getRule(key);
        if (rule instanceof GameRules.BooleanValue flag) {
            flag.set(Boolean.parseBoolean(value), server);
            return true;
        }
        if (rule instanceof GameRules.IntegerValue number
                && new GameRules().getRule(key) instanceof GameRules.IntegerValue scratch
                && scratch.tryDeserialize(value)) {
            number.set(scratch.get(), server);
            return true;
        }
        return false;
    }
}
