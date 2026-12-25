// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.UUID;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.DoubleTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;

/**
 * Where an entity was first added to a world (ADR-051), saved under Paper's keys {@code
 * Paper.Origin} and {@code Paper.OriginWorld}. It is a field of the entity object and not part of
 * the plugin data holder: a respawned player is a new object and, as on Paper, gets an origin of
 * its own.
 *
 * <p>Recording needs running plugins. Load and save look at the data only (ADR-019 section 3).
 *
 * @param worldId the Bukkit UUID of the world; {@code null} when the saved data named none
 */
public record EntityOriginData(double x, double y, double z, UUID worldId) {

    private static final String POSITION = "Paper.Origin";
    private static final String WORLD = "Paper.OriginWorld";

    /** The start of tracking: an entity without an origin, or without its world, gets one. */
    public static void record(Entity entity) {
        if (!PluginService.active()) {
            return;
        }
        EntityPluginDataCarrier carrier = (EntityPluginDataCarrier) entity;
        EntityOriginData known = carrier.eris$origin();
        if (known != null && known.worldId() != null) {
            return;
        }
        UUID world = worldIdOf(entity);
        if (known != null) {
            if (world != null) {
                carrier.eris$origin(new EntityOriginData(known.x, known.y, known.z, world));
            }
        } else if (finite(entity.getX(), entity.getY(), entity.getZ())) {
            carrier.eris$origin(
                    new EntityOriginData(entity.getX(), entity.getY(), entity.getZ(), world));
        }
    }

    /** The Bukkit UUID of the entity's world, or {@code null} when the bridge has none. */
    public static UUID worldIdOf(Entity entity) {
        var bridge = PluginService.bridge();
        if (bridge == null) {
            return null;
        }
        return bridge.worlds()
                .byKey(entity.level().dimension().location().toString())
                .map(world -> world.uuid())
                .orElse(null);
    }

    /** The end of {@code Entity#saveWithoutId}. */
    public void save(CompoundTag tag) {
        ListTag position = new ListTag();
        position.add(DoubleTag.valueOf(x));
        position.add(DoubleTag.valueOf(y));
        position.add(DoubleTag.valueOf(z));
        tag.put(POSITION, position);
        if (worldId != null) {
            tag.putUUID(WORLD, worldId);
        }
    }

    /** The saved origin, or {@code null} when there is none that is three finite numbers. */
    public static EntityOriginData read(CompoundTag tag) {
        if (!tag.contains(POSITION, Tag.TAG_LIST)) {
            return null;
        }
        ListTag position = tag.getList(POSITION, Tag.TAG_DOUBLE);
        if (position.size() != 3) {
            return null;
        }
        double x = position.getDouble(0);
        double y = position.getDouble(1);
        double z = position.getDouble(2);
        if (!finite(x, y, z)) {
            return null;
        }
        return new EntityOriginData(x, y, z, tag.hasUUID(WORLD) ? tag.getUUID(WORLD) : null);
    }

    private static boolean finite(double x, double y, double z) {
        return Double.isFinite(x) && Double.isFinite(y) && Double.isFinite(z);
    }
}
