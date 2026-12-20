// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedMob;

/**
 * A {@code Mob} that is not a {@code Creature} (a slime, a ghast, a phantom). Plugins branch on
 * these types with {@code instanceof} (GriefPrevention protects livestock by {@code Animals}); the
 * members they add to the entity chain throw a clear {@link UnsupportedOperationException} until
 * the bridge carries them. Picked by {@link ErisObjects} from the API's class of the entity type,
 * so a mod's entity (no API class) stays a plain living entity. Known difference: under the
 * CraftBukkit facade an entity keeps the facade's class.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
final class ErisMob extends UnsupportedMob {

    ErisMob(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // The bridge carries no AI state yet: a mob has no target and is not leashed.

    @Override
    public org.bukkit.entity.LivingEntity getTarget() {
        return null;
    }

    @Override
    public boolean isLeashed() {
        return false;
    }

    @Override
    public org.bukkit.entity.Entity getLeashHolder() {
        throw new IllegalStateException("Entity not leashed");
    }
}
