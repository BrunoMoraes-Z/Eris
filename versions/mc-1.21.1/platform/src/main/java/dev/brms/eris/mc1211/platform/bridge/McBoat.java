// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.BoatBridge;
import dev.brms.eris.mc1211.platform.mixin.BoatAccess;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.vehicle.Boat;

/** The boat members of an entity (ADR-062), resolved on every call. */
final class McBoat implements BoatBridge {

    private final McEntity entity;

    McBoat(McEntity entity) {
        this.entity = entity;
    }

    private Boat boat() {
        Entity live = entity.live();
        return live instanceof Boat boat ? boat : null;
    }

    @Override
    public String variant() {
        Boat boat = boat();
        return boat == null ? "oak" : boat.getVariant().getName();
    }

    @Override
    public void setVariant(String name) {
        entity.bridge.requireMainThread("boat variant");
        // Read on every call: NeoForge lets mods add values. Boat.Type#byName falls back to oak.
        for (Boat.Type type : Boat.Type.values()) {
            if (type.getName().equals(name)) {
                Boat boat = boat();
                if (boat != null) {
                    boat.setVariant(type);
                }
                return;
            }
        }
        throw new IllegalArgumentException("Not a boat type: " + name);
    }

    @Override
    public Status status() {
        entity.bridge.requireMainThread("boat status");
        Boat boat = boat();
        if (boat == null || !boat.isAddedToLevel()) {
            return Status.NOT_IN_WORLD;
        }
        // As Paper's CraftBoat#getStatus: the last tick's answer, computed for a boat not ticked.
        Boat.Status known = ((BoatAccess) boat).eris$status();
        return Status.valueOf(
                (known != null ? known : ((BoatAccess) boat).eris$computeStatus()).name());
    }

    @Override
    public String itemKey() {
        Boat boat = boat();
        return boat == null
                ? "minecraft:oak_boat"
                : BuiltInRegistries.ITEM.getKey(boat.getDropItem()).toString();
    }
}
