// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.PlayerBridge;
import net.minecraft.world.entity.LivingEntity;
import org.bukkit.craftbukkit.CraftServer;

/** Living entities of the facade (see {@link CraftEntity} for the shape debt). */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public abstract class CraftLivingEntity extends CraftEntity {

    protected CraftLivingEntity(CraftServer server, PlayerBridge bridge) {
        super(server, bridge);
    }

    @Override
    public abstract LivingEntity getHandle();
}
