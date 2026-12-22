// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.ErisProjectile;
import org.bukkit.craftbukkit.CraftServer;

/**
 * The facade wrapper of a projectile (an arrow, a snowball, a fireball, a modded projectile): a
 * {@link CraftEntity} that is a Bukkit {@code Projectile}. The members of {@code Projectile} are
 * inherited from the generated {@code CraftProjectileBase}, which forwards to the {@link
 * ErisProjectile} this entity owns; that object is told that this wrapper is the one plugins see,
 * so a shooter set through it and the result of {@code getShooter} carry this object (ADR-025).
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftProjectile extends CraftProjectileBase {

    private final ErisProjectile projectile;

    public CraftProjectile(CraftServer server, EntityBridge bridge) {
        this(server, bridge, new ErisProjectile(server, bridge));
    }

    /** For a projectile of a narrower type, whose delegate is of that type. */
    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    protected CraftProjectile(CraftServer server, EntityBridge bridge, ErisProjectile projectile) {
        super(server, bridge);
        this.projectile = projectile;
        projectile.adoptedBy(this);
    }

    @Override
    protected final org.bukkit.entity.Projectile projectileDelegate() {
        return projectile;
    }
}
