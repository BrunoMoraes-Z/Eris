// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.JsonOps;
import dev.brms.eris.bridge.WorldCreation;
import dev.brms.eris.bridge.WorldEnvironment;
import dev.brms.eris.bridge.WorldRequest;
import net.minecraft.core.RegistryAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtOps;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceKey;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;
import net.minecraft.world.level.biome.MultiNoiseBiomeSource;
import net.minecraft.world.level.biome.MultiNoiseBiomeSourceParameterLists;
import net.minecraft.world.level.biome.TheEndBiomeSource;
import net.minecraft.world.level.chunk.ChunkGenerator;
import net.minecraft.world.level.dimension.BuiltinDimensionTypes;
import net.minecraft.world.level.dimension.LevelStem;
import net.minecraft.world.level.levelgen.DebugLevelSource;
import net.minecraft.world.level.levelgen.FlatLevelSource;
import net.minecraft.world.level.levelgen.NoiseBasedChunkGenerator;
import net.minecraft.world.level.levelgen.NoiseGeneratorSettings;
import net.minecraft.world.level.levelgen.flat.FlatLevelGeneratorSettings;
import net.minecraft.world.level.levelgen.presets.WorldPreset;
import net.minecraft.world.level.levelgen.presets.WorldPresets;

/**
 * The terrain of a plugin world (ADR-068 section 3). Two things are kept apart: the stem that is
 * stored in the world's {@code level.dat}, and the stem that runs. A world with the server's own
 * terrain stores the vanilla preset, so that Paper can read it, and runs the server's generator.
 * Wrong terrain cannot be undone, so a stem that does not decode completely is never replaced by
 * another one.
 */
final class WorldStems {

    private WorldStems() {}

    /** The one of the three vanilla dimensions that a world of this environment fills. */
    static ResourceKey<LevelStem> slot(WorldEnvironment environment) throws WorldRefusal {
        return switch (environment) {
            case NORMAL -> LevelStem.OVERWORLD;
            case NETHER -> LevelStem.NETHER;
            case THE_END -> LevelStem.END;
            case CUSTOM ->
                    throw new WorldRefusal(
                            WorldCreation.Reason.FAILED,
                            "A world cannot be created with the CUSTOM environment");
        };
    }

    static LevelStem preset(
            RegistryAccess registries,
            ResourceKey<WorldPreset> preset,
            ResourceKey<LevelStem> slot) {
        return registries
                .registryOrThrow(Registries.WORLD_PRESET)
                .getHolderOrThrow(preset)
                .value()
                .createWorldDimensions()
                .get(slot)
                .orElseThrow(() ->
                        new IllegalStateException(
                                preset.location() + " has no " + slot.location()));
    }

    /** Whether a world asked for in this way has the server's own terrain. */
    static boolean asksServerTerrain(WorldRequest request) {
        return request.environment() != WorldEnvironment.NORMAL
                || request.terrain() == WorldRequest.Terrain.NORMAL;
    }

    /** The stem that a new world stores. */
    static LevelStem requested(RegistryAccess registries, WorldRequest request)
            throws WorldRefusal {
        ResourceKey<LevelStem> slot = slot(request.environment());
        ResourceKey<WorldPreset> preset =
                asksServerTerrain(request)
                        ? WorldPresets.NORMAL
                        : switch (request.terrain()) {
                            case NORMAL -> WorldPresets.NORMAL;
                            case FLAT -> WorldPresets.FLAT;
                            case AMPLIFIED -> WorldPresets.AMPLIFIED;
                            case LARGE_BIOMES -> WorldPresets.LARGE_BIOMES;
                        };
        LevelStem stem = preset(registries, preset, slot);
        String settings = request.generatorSettings();
        if (preset == WorldPresets.FLAT && settings != null && !settings.isBlank()) {
            return flat(registries, stem, settings);
        }
        return stem;
    }

    private static LevelStem flat(RegistryAccess registries, LevelStem preset, String settings)
            throws WorldRefusal {
        JsonObject json;
        try {
            json = GsonHelper.parse(settings);
        } catch (JsonParseException e) {
            throw badSettings("they are not a JSON object", e);
        }
        if (json.size() == 0) {
            return preset;
        }
        DataResult<FlatLevelGeneratorSettings> result =
                FlatLevelGeneratorSettings.CODEC.parse(
                        registries.createSerializationContext(JsonOps.INSTANCE), json);
        if (result.error().isPresent()) {
            throw badSettings(result.error().get().message(), null);
        }
        FlatLevelGeneratorSettings parsed = result.result().orElseThrow();
        // The codec replaces an unknown block with air and an unknown biome with plains, and
        // drops unknown structure sets, all without an error.
        JsonElement layers = json.get("layers");
        for (int i = 0; layers != null && i < layers.getAsJsonArray().size(); i++) {
            JsonObject layer = layers.getAsJsonArray().get(i).getAsJsonObject();
            String block = layer.has("block") ? layer.get("block").getAsString() : "";
            if (!hasLayer(parsed, i, block)) {
                throw badSettings("unknown block in layer " + layer, null);
            }
        }
        if (json.has("biome") && !hasBiome(parsed, json.get("biome").getAsString())) {
            throw badSettings("unknown biome " + json.get("biome"), null);
        }
        if (json.has("structure_overrides") && parsed.structureOverrides().isEmpty()) {
            throw badSettings("unknown structure sets", null);
        }
        return new LevelStem(preset.type(), new FlatLevelSource(parsed));
    }

    private static WorldRefusal badSettings(String why, Throwable cause) {
        return new WorldRefusal(
                WorldCreation.Reason.FAILED,
                "The generator settings of the flat world cannot be read: " + why,
                cause);
    }

    private static boolean hasBiome(FlatLevelGeneratorSettings settings, String biome) {
        ResourceLocation id = ResourceLocation.tryParse(biome);
        return id != null
                && settings.getBiome()
                        .unwrapKey()
                        .map(k -> k.location())
                        .equals(java.util.Optional.of(id));
    }

    private static boolean hasLayer(FlatLevelGeneratorSettings settings, int index, String block) {
        ResourceLocation id = ResourceLocation.tryParse(block);
        return !block.isEmpty()
                && id != null
                && index < settings.getLayersInfo().size()
                && BuiltInRegistries.BLOCK
                        .getKey(settings.getLayersInfo().get(index).getBlockState().getBlock())
                        .equals(id);
    }

    static CompoundTag encode(RegistryAccess registries, LevelStem stem) throws WorldRefusal {
        DynamicOps<Tag> ops = registries.createSerializationContext(NbtOps.INSTANCE);
        DataResult<Tag> result = LevelStem.CODEC.encodeStart(ops, stem);
        if (result.error().isPresent() || !(result.result().orElse(null) instanceof CompoundTag)) {
            throw new WorldRefusal(
                    WorldCreation.Reason.FAILED,
                    "The terrain cannot be stored: "
                            + result.error().map(DataResult.Error::message).orElse("not a map"));
        }
        return (CompoundTag) result.result().orElseThrow();
    }

    /** Decodes a stored stem, completely or not at all. */
    static LevelStem decode(RegistryAccess registries, CompoundTag tag) throws WorldRefusal {
        DynamicOps<Tag> ops = registries.createSerializationContext(NbtOps.INSTANCE);
        DataResult<LevelStem> result = LevelStem.CODEC.parse(ops, tag);
        if (result.error().isPresent()) {
            throw unreadable(result.error().get().message());
        }
        LevelStem stem = result.result().orElseThrow();
        if (stem.generator() instanceof FlatLevelSource flat) {
            CompoundTag settings = tag.getCompound("generator").getCompound("settings");
            ListTag layers = settings.getList("layers", Tag.TAG_COMPOUND);
            for (int i = 0; i < layers.size(); i++) {
                String block = layers.getCompound(i).getString("block");
                if (!hasLayer(flat.settings(), i, block)) {
                    throw unreadable("unknown block \"" + block + "\" in a flat layer");
                }
            }
            if (settings.contains("biome")
                    && !hasBiome(flat.settings(), settings.getString("biome"))) {
                throw unreadable("unknown biome " + settings.getString("biome"));
            }
            if (settings.contains("structure_overrides")
                    && flat.settings().structureOverrides().isEmpty()) {
                throw unreadable("unknown structure sets");
            }
        }
        return stem;
    }

    private static WorldRefusal unreadable(String why) {
        return new WorldRefusal(
                WorldCreation.Reason.UNREADABLE,
                "The stored terrain of the world cannot be read: " + why);
    }

    /**
     * Whether a stored stem is the vanilla default of its dimension, as Paper writes it. Decided by
     * content: the dimension type, the noise settings and the biome preset.
     */
    static boolean isVanillaDefault(LevelStem stem, ResourceKey<LevelStem> slot) {
        if (!(stem.generator() instanceof NoiseBasedChunkGenerator noise)) {
            return false;
        }
        if (slot == LevelStem.OVERWORLD) {
            return stem.type().is(BuiltinDimensionTypes.OVERWORLD)
                    && noise.stable(NoiseGeneratorSettings.OVERWORLD)
                    && noise.getBiomeSource() instanceof MultiNoiseBiomeSource biomes
                    && biomes.stable(MultiNoiseBiomeSourceParameterLists.OVERWORLD);
        }
        if (slot == LevelStem.NETHER) {
            return stem.type().is(BuiltinDimensionTypes.NETHER)
                    && noise.stable(NoiseGeneratorSettings.NETHER)
                    && noise.getBiomeSource() instanceof MultiNoiseBiomeSource biomes
                    && biomes.stable(MultiNoiseBiomeSourceParameterLists.NETHER);
        }
        return stem.type().is(BuiltinDimensionTypes.END)
                && noise.stable(NoiseGeneratorSettings.END)
                && noise.getBiomeSource() instanceof TheEndBiomeSource;
    }

    /** The stem that runs for a world with the server's own terrain. */
    static LevelStem serverTerrain(ServerContext server, ResourceKey<LevelStem> slot)
            throws WorldRefusal {
        LevelStem own = server.dimensions().apply(slot).orElse(null);
        if (own != null && (slot != LevelStem.OVERWORLD || isNormal(own.generator()))) {
            return own;
        }
        // A copy of the preset for each world: refreshing the shared one could disturb another
        // world that is generating with it.
        RegistryAccess registries = server.registries();
        return ready(
                decode(
                        registries,
                        encode(registries, preset(registries, WorldPresets.NORMAL, slot))));
    }

    /** Whether the server's overworld generator is what a NORMAL world type asks for. */
    private static boolean isNormal(ChunkGenerator generator) {
        if (generator instanceof FlatLevelSource || generator instanceof DebugLevelSource) {
            return false;
        }
        return !(generator instanceof NoiseBasedChunkGenerator noise
                && (noise.stable(NoiseGeneratorSettings.AMPLIFIED)
                        || noise.stable(NoiseGeneratorSettings.LARGE_BIOMES)));
    }

    /**
     * A generator that is not one of the server's dimensions has to read its biomes' features
     * again, after the biome modifiers of the mods.
     */
    static LevelStem ready(LevelStem stem) {
        stem.generator().refreshFeaturesPerStep();
        return stem;
    }
}
