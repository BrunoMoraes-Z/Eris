// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.ExperienceOrbBridge;
import dev.brms.eris.mc1211.platform.ExperienceOrbData;
import net.minecraft.world.entity.ExperienceOrb;

/** The orb members of an entity (ADR-071 "Mob data", G3), resolved on every call. */
final class McExperienceOrb implements ExperienceOrbBridge {

    private final McEntity entity;

    McExperienceOrb(McEntity entity) {
        this.entity = entity;
    }

    private ExperienceOrb read() {
        // handle(), not live(): a merge or pickup listener reads the orb that is going.
        return entity.handle() instanceof ExperienceOrb orb ? orb : null;
    }

    private ExperienceOrb written(String operation) {
        entity.bridge.requireMainThread(operation);
        return entity.writable() instanceof ExperienceOrb orb ? orb : null;
    }

    @Override
    public int value() {
        ExperienceOrb orb = read();
        return orb == null ? 0 : orb.value;
    }

    @Override
    public void setValue(int points) {
        ExperienceOrb orb = written("experience orb value");
        if (orb != null) {
            orb.value = Math.max(0, points);
            // The game saves a short: only a value a plugin wrote is kept whole.
            ((ExperienceOrbData) orb).eris$keepValue();
        }
    }

    @Override
    public int count() {
        ExperienceOrb orb = read();
        return orb == null ? 0 : ((ExperienceOrbData) orb).eris$count();
    }

    @Override
    public void setCount(int count) {
        ExperienceOrb orb = written("experience orb count");
        if (orb != null) {
            // The game removes the orb at exactly 0: below 1 it would pay for ever.
            ((ExperienceOrbData) orb).eris$count(Math.max(1, count));
        }
    }
}
