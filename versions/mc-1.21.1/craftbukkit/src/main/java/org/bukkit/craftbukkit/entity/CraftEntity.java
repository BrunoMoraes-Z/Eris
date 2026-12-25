// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.RetainedWrapper;
import dev.brms.eris.mc1211.paper.ErisEntity;
import net.minecraft.world.entity.Entity;
import org.bukkit.craftbukkit.CraftServer;

/**
 * Root of the facade's entity classes (ADR-012): the wrapper of an entity that is neither living
 * nor a player, and the superclass of {@code CraftLivingEntity}, {@code CraftHumanEntity} and
 * {@code CraftPlayer}. {@link #getHandle()} returns the live Minecraft entity.
 *
 * <p>The game replaces the object of a non-player entity when it changes dimension, so the handle
 * is read from the game on each call. Off the main thread, and after the entity is gone, the last
 * handle seen is returned.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftEntity extends ErisEntity implements RetainedWrapper {

    /** As in CraftBukkit: the server that created this entity. */
    protected final CraftServer server;

    private volatile Entity lastHandle;

    public CraftEntity(CraftServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        if (server.isPrimaryThread()) {
            this.lastHandle = (Entity) bridge.nativeHandle();
        }
    }

    /**
     * The Minecraft entity behind this wrapper.
     *
     * @throws IllegalStateException when the entity never was available to this object
     */
    public Entity getHandle() {
        if (!server.isPrimaryThread()) {
            Entity cached = lastHandle;
            if (cached != null) {
                return cached;
            }
        }
        Entity current = (Entity) entityBridge().nativeHandle();
        if (current != null) {
            lastHandle = current;
            return current;
        }
        Entity last = lastHandle;
        if (last == null) {
            throw new IllegalStateException("Entity " + getUniqueId() + " has no handle");
        }
        return last;
    }

    /** As Paper's {@code setHandle}: the old object of a dimension change is let go. */
    @Override
    public void heldBy(Object gameEntity) {
        lastHandle = (Entity) gameEntity;
    }

    /** As Paper: the handle without any validity check. */
    public Entity getHandleRaw() {
        return getHandle();
    }
}
