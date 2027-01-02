// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.StringTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BeaconBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.SkullBlockEntity;

/**
 * The data of the spawner, skull, banner, beacon and sign block entities that the Paper API exposes
 * as typed state. Only the vanilla block entity types on vanilla blocks, and only the keys of each
 * type.
 *
 * <p>A write starts from what the live block entity saves now and overlays the keys, so everything
 * else stays. NeoForge loads {@code NeoForgeData} and {@code neoforge:attachments} only when they
 * are present, so both are taken out before loading: the live objects a mod may hold are not
 * replaced. {@code PublicBukkitValues} stays in, because loading without it clears the plugin data.
 */
public final class BlockEntityTypedData {

    private static final Map<String, List<String>> KEYS =
            Map.of(
                    "minecraft:mob_spawner",
                    List.of(
                            "Delay",
                            "MinSpawnDelay",
                            "MaxSpawnDelay",
                            "SpawnCount",
                            "MaxNearbyEntities",
                            "RequiredPlayerRange",
                            "SpawnRange",
                            "SpawnData",
                            "SpawnPotentials"),
                    "minecraft:skull",
                    List.of("profile", "note_block_sound", "custom_name"),
                    "minecraft:banner",
                    List.of("patterns", "CustomName"),
                    "minecraft:beacon",
                    List.of("Levels", "primary_effect", "secondary_effect", "CustomName", "Lock"),
                    "minecraft:sign",
                    List.of("front_text", "back_text", "is_waxed"),
                    "minecraft:hanging_sign",
                    List.of("front_text", "back_text", "is_waxed"));

    private BlockEntityTypedData() {}

    /** The keys of the block entity, empty when it is not of a typed state. Server thread only. */
    public static Optional<byte[]> read(ServerLevel level, BlockEntity entity) {
        List<String> keys = entity == null ? null : keys(entity);
        if (keys == null) {
            return Optional.empty();
        }
        CompoundTag saved = entity.saveWithoutMetadata(level.registryAccess());
        CompoundTag out = new CompoundTag();
        for (String key : keys) {
            Tag value = saved.get(key);
            if (value != null) {
                out.put(key, value);
            }
        }
        return Optional.of(PluginDataBytes.write(out));
    }

    /**
     * Server thread only; {@code level} is null for an unloaded world. The bytes are parsed first,
     * so bad ones are refused wherever they go.
     */
    public static boolean write(ServerLevel level, BlockPos pos, String type, byte[] nbt) {
        CompoundTag values = PluginDataBytes.parse(nbt, "Block entity");
        BlockEntity entity = level == null ? null : level.getBlockEntity(pos);
        if (entity == null || values == null) {
            return false;
        }
        List<String> keys = keys(entity);
        if (keys == null || !typeKey(entity).equals(type)) {
            return false;
        }
        CompoundTag tag = entity.saveWithoutMetadata(level.registryAccess());
        for (String key : keys) {
            Tag value = values.get(key);
            // A beacon's tier is the game's own count and is never loaded.
            if (value != null && !key.equals("Levels")) {
                tag.put(key, value);
            }
        }
        // The game keeps a beacon's name when the key is absent, and reads an empty one badly.
        boolean clearName =
                entity instanceof BeaconBlockEntity
                        && values.get("CustomName") instanceof StringTag none
                        && none.getAsString().isEmpty();
        if (clearName) {
            tag.remove("CustomName");
        }
        // A head without an owner: loading a tag without a profile keeps the old one.
        boolean clearOwner =
                entity instanceof SkullBlockEntity
                        && values.get("profile") instanceof StringTag none
                        && none.getAsString().isEmpty();
        if (clearOwner) {
            tag.remove("profile");
        }
        tag.remove("NeoForgeData");
        tag.remove("neoforge:attachments");
        entity.loadWithComponents(tag, level.registryAccess());
        if (clearOwner) {
            ((SkullBlockEntity) entity).setOwner(null);
        }
        if (clearName) {
            ((BeaconBlockEntity) entity).setCustomName(null);
        }
        entity.setChanged();
        var state = level.getBlockState(pos);
        level.sendBlockUpdated(pos, state, state, 3);
        return true;
    }

    private static List<String> keys(BlockEntity entity) {
        String block =
                BuiltInRegistries.BLOCK.getKey(entity.getBlockState().getBlock()).getNamespace();
        return block.equals("minecraft") ? KEYS.get(typeKey(entity)) : null;
    }

    private static String typeKey(BlockEntity entity) {
        return String.valueOf(BuiltInRegistries.BLOCK_ENTITY_TYPE.getKey(entity.getType()));
    }
}
