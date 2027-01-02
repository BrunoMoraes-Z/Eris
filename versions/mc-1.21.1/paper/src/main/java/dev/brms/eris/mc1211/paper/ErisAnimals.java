// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedAnimals;

/**
 * An {@code Animals} (a cow, a pig, a sheep, a chicken; also the tameable ones, a wolf or a horse,
 * which are not {@code Tameable} yet). Plugins branch on these types with {@code instanceof}
 * (GriefPrevention protects livestock by {@code Animals}); the members they add to the entity chain
 * throw a clear {@link UnsupportedOperationException} until the bridge carries them. Picked by
 * {@link ErisObjects} from the API's class of the entity type, so a mod's entity (no API class)
 * stays a plain living entity. Under the CraftBukkit facade the facade's class owns one of these
 * and forwards to it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisAnimals extends UnsupportedAnimals {

    public ErisAnimals(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    @Override
    public int getLoveModeTicks() {
        return 0;
    }

    @Override
    public boolean isLoveMode() {
        return false;
    }

    @Override
    public java.util.UUID getBreedCause() {
        return null;
    }

    @Override
    public boolean isBreedItem(org.bukkit.inventory.ItemStack stack) {
        return false;
    }

    @Override
    public boolean isBreedItem(org.bukkit.Material material) {
        return false;
    }
}
