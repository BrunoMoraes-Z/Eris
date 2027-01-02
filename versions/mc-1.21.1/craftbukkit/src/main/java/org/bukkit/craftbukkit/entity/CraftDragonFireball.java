// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisDragonFireball;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The facade wrapper of a {@code DragonFireball}: the members beyond {@code Projectile} forward.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftDragonFireball extends CraftDragonFireballBase {

    public CraftDragonFireball(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisDragonFireball(server, bridge));
    }

    private CraftDragonFireball(
            CraftServer server, EntityBridge bridge, ErisDragonFireball delegate) {
        super(server, bridge, delegate);
        this.fireball = delegate;
    }

    private final ErisDragonFireball fireball;

    @Override
    protected final org.bukkit.entity.DragonFireball fireballDelegate() {
        return fireball;
    }
}
