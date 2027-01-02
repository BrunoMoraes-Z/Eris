// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.SlimeBridge;
import net.minecraft.world.entity.monster.Slime;

/**
 * The slime members of an entity (ADR-071 "Mob data"), resolved on every call. Whether it wanders
 * is a state only Paper has: it is not acted on yet (ADR-071 piece G9), so it always answers {@code
 * true} and the write does nothing.
 */
final class McSlime implements SlimeBridge {

    private final McEntity entity;

    McSlime(McEntity entity) {
        this.entity = entity;
    }

    @Override
    public int size() {
        // handle(), not live(): a death or split listener reads the one that is going.
        return entity.handle() instanceof Slime slime ? slime.getSize() : 0;
    }

    @Override
    public void setSize(int size) {
        entity.bridge.requireMainThread("slime size");
        if (entity.writable() instanceof Slime slime) {
            // As CraftSlime: the health is filled only for a slime that lives.
            slime.setSize(size, slime.isAlive());
        }
    }

    @Override
    public boolean canWander() {
        return true;
    }

    @Override
    public void setWander(boolean wander) {
        entity.bridge.requireMainThread("slime wander");
    }
}
