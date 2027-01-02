// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.ErisLivingEntity;
import dev.brms.eris.mc1211.paper.ErisServer;
import net.minecraft.world.entity.LivingEntity;
import org.bukkit.craftbukkit.CraftServer;

/**
 * Living entities of the facade. Java has single inheritance, so the members of {@code
 * LivingEntity} are inherited from the generated {@code CraftLivingEntityBase}, which forwards to
 * the Eris object this class owns; that object is told that this wrapper is the one plugins see.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftLivingEntity extends CraftLivingEntityBase {

    /** The Eris implementation, kept private to this chain. */
    public static final class Delegate extends ErisLivingEntity {
        public Delegate(ErisServer server, LivingEntityBridge bridge) {
            super(server, bridge);
        }
    }

    private final ErisLivingEntity living;

    public CraftLivingEntity(CraftServer server, LivingEntityBridge bridge) {
        this(server, bridge, new Delegate(server, bridge));
    }

    @SuppressWarnings("this-escape") // the delegate learns its owner after construction
    protected CraftLivingEntity(
            CraftServer server, LivingEntityBridge bridge, ErisLivingEntity delegate) {
        super(server, bridge);
        this.living = delegate;
        delegate.adoptedBy(this);
    }

    @Override
    protected final ErisLivingEntity livingDelegate() {
        return living;
    }

    @Override
    public LivingEntity getHandle() {
        return (LivingEntity) super.getHandle();
    }

    @Override
    public void setArrowsInBody(int count) {
        livingDelegate().setArrowsInBody(count);
    }
}
