// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.mc1211.paper.generated.UnsupportedCreatureSpawner;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.entity.EntityType;

/**
 * A spawner state over the tags of the block entity ({@link EntityData}), as Paper 1.21.1's {@code
 * CraftCreatureSpawner}. Delays above 32767 are saved as 32767 (Paper keeps them in keys of its
 * own). The entity snapshot and spawner entry methods are not implemented.
 */
@SuppressWarnings({"unchecked", "removal", "deprecation"}) // erased stubs inherited
public final class ErisCreatureSpawner extends UnsupportedCreatureSpawner {

    ErisCreatureSpawner(ErisBlock block, ErisBlockData data, boolean placed, StateData pluginData) {
        super(block, data, placed, pluginData);
    }

    /** The tags a spawner without data has: the vanilla defaults. */
    static Map<String, Object> defaults() {
        Map<String, Object> tags = new LinkedHashMap<>();
        tags.put("Delay", (short) 20);
        tags.put("MaxNearbyEntities", (short) 6);
        tags.put("MaxSpawnDelay", (short) 800);
        tags.put("MinSpawnDelay", (short) 200);
        tags.put("RequiredPlayerRange", (short) 16);
        tags.put("SpawnCount", (short) 4);
        tags.put("SpawnPotentials", new ArrayList<>());
        tags.put("SpawnRange", (short) 4);
        return tags;
    }

    private EntityData entity() {
        return stateData().entity();
    }

    private int number(String key, int fallback) {
        return EntityData.number(entity().view(), key, fallback);
    }

    private void set(String key, int value) {
        short saved = (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, value));
        entity().edit(tags -> tags.put(key, saved));
    }

    private String spawnedKey() {
        Map<String, Object> data = EntityData.map(entity().view().get("SpawnData"));
        Map<String, Object> spawned = data == null ? null : EntityData.map(data.get("entity"));
        return spawned != null && spawned.get("id") instanceof String id ? id : null;
    }

    @Override
    public EntityType getSpawnedType() {
        String key = spawnedKey();
        if (key == null) {
            return null;
        }
        EntityType type = ErisEntity.typeOf(key.indexOf(':') < 0 ? "minecraft:" + key : key);
        return type == EntityType.UNKNOWN ? null : type;
    }

    @Override
    public void setSpawnedType(EntityType creatureType) {
        if (creatureType == null) {
            entity().edit(tags -> {
                Map<String, Object> data = new LinkedHashMap<>();
                data.put("entity", new LinkedHashMap<>());
                tags.put("SpawnData", data);
                tags.put("SpawnPotentials", new ArrayList<>());
            });
            return;
        }
        if (creatureType == EntityType.UNKNOWN) {
            throw new IllegalArgumentException(
                    "Can't spawn EntityType " + creatureType + " from mob spawners!");
        }
        String key = creatureType.getKey().toString();
        entity().edit(tags -> {
            // As the game: only the id of the next entity changes.
            Map<String, Object> data = copyOf(next(tags));
            Map<String, Object> spawned = copyOf(EntityData.map(data.get("entity")));
            spawned.put("id", key);
            data.put("entity", spawned);
            tags.put("SpawnData", data);
            tags.put("SpawnPotentials", new ArrayList<>());
        });
    }

    private static Map<String, Object> next(Map<String, Object> tags) {
        Map<String, Object> data = EntityData.map(tags.get("SpawnData"));
        if (data != null) {
            return data;
        }
        List<Object> potentials = EntityData.list(tags.get("SpawnPotentials"));
        Map<String, Object> first = potentials.isEmpty() ? null : EntityData.map(potentials.get(0));
        return first == null ? null : EntityData.map(first.get("data"));
    }

    private static Map<String, Object> copyOf(Map<String, Object> map) {
        return map == null ? new LinkedHashMap<>() : new LinkedHashMap<>(map);
    }

    @Override
    public String getCreatureTypeName() {
        EntityType type = getSpawnedType();
        return type == null ? null : type.getKey().toString();
    }

    @Override
    public void setCreatureTypeByName(String creatureType) {
        if (creatureType == null) {
            throw new IllegalArgumentException();
        }
        String name = creatureType.toLowerCase(Locale.ROOT);
        EntityType type = ErisEntity.typeOf(name.indexOf(':') < 0 ? "minecraft:" + name : name);
        setSpawnedType(type == EntityType.UNKNOWN ? null : type);
    }

    @Override
    public int getDelay() {
        return number("Delay", 20);
    }

    @Override
    public void setDelay(int delay) {
        set("Delay", delay);
    }

    @Override
    public int getMinSpawnDelay() {
        return number("MinSpawnDelay", 200);
    }

    @Override
    public void setMinSpawnDelay(int delay) {
        if (delay > getMaxSpawnDelay()) {
            throw new IllegalArgumentException(
                    "Minimum Spawn Delay must be less than or equal to Maximum Spawn Delay");
        }
        set("MinSpawnDelay", delay);
    }

    @Override
    public int getMaxSpawnDelay() {
        return number("MaxSpawnDelay", 800);
    }

    @Override
    public void setMaxSpawnDelay(int delay) {
        if (delay <= 0) {
            throw new IllegalArgumentException("Maximum Spawn Delay must be greater than 0.");
        }
        if (delay < getMinSpawnDelay()) {
            throw new IllegalArgumentException(
                    "Maximum Spawn Delay must be greater than or equal to Minimum Spawn Delay");
        }
        set("MaxSpawnDelay", delay);
    }

    @Override
    public int getSpawnCount() {
        return number("SpawnCount", 4);
    }

    @Override
    public void setSpawnCount(int spawnCount) {
        set("SpawnCount", spawnCount);
    }

    @Override
    public int getMaxNearbyEntities() {
        return number("MaxNearbyEntities", 6);
    }

    @Override
    public void setMaxNearbyEntities(int maxNearbyEntities) {
        set("MaxNearbyEntities", maxNearbyEntities);
    }

    @Override
    public int getRequiredPlayerRange() {
        return number("RequiredPlayerRange", 16);
    }

    @Override
    public void setRequiredPlayerRange(int requiredPlayerRange) {
        set("RequiredPlayerRange", requiredPlayerRange);
    }

    @Override
    public int getSpawnRange() {
        return number("SpawnRange", 4);
    }

    @Override
    public void setSpawnRange(int spawnRange) {
        set("SpawnRange", spawnRange);
    }
}
