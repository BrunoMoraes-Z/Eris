// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.FishingHookBridge;
import java.util.Optional;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.projectile.FishingHook;

/** A fishing bobber (ADR-043 section 7). */
final class McFishingHook extends McEntity implements FishingHookBridge {

    McFishingHook(ErisGameBridge bridge, FishingHook hook) {
        super(bridge, hook);
    }

    @Override
    public boolean inOpenWater() {
        return handle() instanceof FishingHook hook && hook.isOpenWaterFishing();
    }

    @Override
    public Optional<EntityBridge> hookedEntity() {
        bridge.requireMainThread("hooked entity");
        if (live() instanceof FishingHook hook) {
            Entity hooked = hook.getHookedIn();
            if (hooked != null) {
                return Optional.of(bridge.entity(hooked));
            }
        }
        return Optional.empty();
    }
}
