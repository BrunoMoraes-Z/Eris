// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.FishingHookBridge;
import dev.brms.eris.mc1211.paper.ErisFishHook;
import org.bukkit.craftbukkit.CraftServer;

/** The facade wrapper of a {@code FishHook}: the members beyond {@code Projectile} forward. */
@SuppressWarnings({"unchecked", "deprecation", "removal"}) // erased stubs inherited
public class CraftFishHook extends CraftFishHookBase {

    public CraftFishHook(CraftServer server, FishingHookBridge bridge) {
        this(server, bridge, new ErisFishHook(server, bridge));
    }

    private CraftFishHook(CraftServer server, FishingHookBridge bridge, ErisFishHook delegate) {
        super(server, bridge, delegate);
        this.fishHook = delegate;
    }

    private final ErisFishHook fishHook;

    @Override
    protected final org.bukkit.entity.FishHook fishHookDelegate() {
        return fishHook;
    }

    /** Paper's typed handle. */
    @Override
    public net.minecraft.world.entity.projectile.FishingHook getHandle() {
        return (net.minecraft.world.entity.projectile.FishingHook) super.getHandle();
    }
}
