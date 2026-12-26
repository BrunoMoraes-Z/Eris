// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BoatBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedBoat;
import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.TreeSpecies;
import org.bukkit.entity.Boat;

/**
 * A boat, a mod's included (ADR-062): the members of Bukkit's {@code Boat} over {@link BoatBridge},
 * as Paper's {@code CraftBoat} answers them. The chest boat extends it. Writes off the server
 * thread are queued to the next tick.
 *
 * <p>The speed, deceleration and work-on-land settings are stored here and have no effect, as on
 * Paper 1.21.1, where nothing but {@code CraftBoat} reads them.
 *
 * <p>Known differences from Paper: a wood Bukkit does not know (a mod's) answers {@code OAK}; the
 * settings last as long as this wrapper.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisBoat extends UnsupportedBoat {

    private final ErisServer server;
    private final EntityBridge bridge;

    private volatile double maxSpeed = 0.4;
    private volatile double occupiedDeceleration = 0.2;
    private volatile double unoccupiedDeceleration = -1;
    private volatile boolean workOnLand;

    public ErisBoat(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    /** Present for every boat, a gone one included: it is fixed by the game class. */
    private BoatBridge boat() {
        return bridge.boat().orElseThrow();
    }

    private void setVariant(String method, String name) {
        BoatBridge boat = boat();
        AsyncGuard.run(server, "Boat#" + method, () -> boat.setVariant(name));
    }

    @Override
    public Boat.Type getBoatType() {
        String name = boat().variant();
        for (Boat.Type type : Boat.Type.values()) {
            if (type.name().equalsIgnoreCase(name)) {
                return type;
            }
        }
        return Boat.Type.OAK;
    }

    @Override
    public void setBoatType(Boat.Type type) {
        if (type == null) {
            throw new IllegalArgumentException("Boat.Type cannot be null");
        }
        setVariant("setBoatType", type.name().toLowerCase(java.util.Locale.ROOT));
    }

    /** Paper's {@code CraftBoat#getTreeSpecies}: the woods of the six old species only. */
    @Override
    public TreeSpecies getWoodType() {
        // An if chain, not a switch: a switch on an enum adds a synthetic class.
        Boat.Type type = getBoatType();
        if (type == Boat.Type.SPRUCE) {
            return TreeSpecies.REDWOOD;
        }
        if (type == Boat.Type.BIRCH) {
            return TreeSpecies.BIRCH;
        }
        if (type == Boat.Type.JUNGLE) {
            return TreeSpecies.JUNGLE;
        }
        if (type == Boat.Type.ACACIA) {
            return TreeSpecies.ACACIA;
        }
        return type == Boat.Type.DARK_OAK ? TreeSpecies.DARK_OAK : TreeSpecies.GENERIC;
    }

    @Override
    public void setWoodType(TreeSpecies species) {
        Objects.requireNonNull(species, "species");
        Boat.Type type = Boat.Type.OAK;
        if (species == TreeSpecies.REDWOOD) {
            type = Boat.Type.SPRUCE;
        } else if (species == TreeSpecies.BIRCH) {
            type = Boat.Type.BIRCH;
        } else if (species == TreeSpecies.JUNGLE) {
            type = Boat.Type.JUNGLE;
        } else if (species == TreeSpecies.ACACIA) {
            type = Boat.Type.ACACIA;
        } else if (species == TreeSpecies.DARK_OAK) {
            type = Boat.Type.DARK_OAK;
        }
        setVariant("setWoodType", type.name().toLowerCase(java.util.Locale.ROOT));
    }

    @Override
    public double getMaxSpeed() {
        return maxSpeed;
    }

    @Override
    public void setMaxSpeed(double speed) {
        if (speed >= 0) {
            maxSpeed = speed;
        }
    }

    @Override
    public double getOccupiedDeceleration() {
        return occupiedDeceleration;
    }

    @Override
    public void setOccupiedDeceleration(double speed) {
        if (speed >= 0) {
            occupiedDeceleration = speed;
        }
    }

    @Override
    public double getUnoccupiedDeceleration() {
        return unoccupiedDeceleration;
    }

    @Override
    public void setUnoccupiedDeceleration(double speed) {
        unoccupiedDeceleration = speed;
    }

    @Override
    public boolean getWorkOnLand() {
        return workOnLand;
    }

    @Override
    public void setWorkOnLand(boolean work) {
        workOnLand = work;
    }

    @Override
    public Boat.Status getStatus() {
        AsyncGuard.catchOp(server, "boat status");
        return Boat.Status.valueOf(boat().status().name());
    }

    @Override
    public Material getBoatMaterial() {
        return MaterialMapping.materialOf(boat().itemKey());
    }

    // Leashable, as Paper's PaperLeashable: the same members a mob's wrapper answers.

    @Override
    public boolean isLeashed() {
        return bridge.leashed();
    }

    @Override
    public org.bukkit.entity.Entity getLeashHolder() {
        return bridge.leashHolder()
                .map(holder -> server.objects().entity(holder))
                .orElseThrow(() -> new IllegalStateException("Entity not leashed"));
    }

    @Override
    public boolean setLeashHolder(org.bukkit.entity.Entity holder) {
        AsyncGuard.catchOp(server, "leash");
        if (holder == null) {
            return bridge.setLeashHolder(null);
        }
        if (!(holder instanceof ErisEntity entity)) {
            throw new IllegalArgumentException("Not an entity of this server: " + holder);
        }
        return bridge.setLeashHolder(entity.entityBridge());
    }
}
