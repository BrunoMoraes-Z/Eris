// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.FishingHookBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedFishHook;
import org.bukkit.entity.Entity;

/**
 * A fishing bobber (ADR-043 section 7): open water and the hooked entity, beside the projectile
 * members. Wait and lure times, angles, weather influence and {@code pullHookedEntity} need game
 * fields NeoForge does not have and say so when called.
 *
 * <p>Public and non-final only so the CraftBukkit facade can delegate to it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisFishHook extends UnsupportedFishHook {

    private final ErisServer server;
    private final FishingHookBridge hook;

    public ErisFishHook(ErisServer server, FishingHookBridge hook) {
        super(server, hook);
        this.server = server;
        this.hook = hook;
    }

    @Override
    public boolean isInOpenWater() {
        return hook.inOpenWater();
    }

    @Override
    public Entity getHookedEntity() {
        AsyncGuard.catchOp(server, "FishHook#getHookedEntity");
        return hook.hookedEntity().map(server.objects()::entity).orElse(null);
    }
}
