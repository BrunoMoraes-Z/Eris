// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.RetainedWrapper;
import dev.brms.eris.mc1211.paper.ErisEntity;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import org.bukkit.craftbukkit.CraftServer;

/**
 * Root of the facade's entity classes (ADR-012): the wrapper of an entity that is neither living
 * nor a player, and the superclass of {@code CraftLivingEntity}, {@code CraftHumanEntity} and
 * {@code CraftPlayer}. {@link #getHandle()} returns the live Minecraft entity.
 *
 * <p>The game replaces the object of a non-player entity when it changes dimension, so the handle
 * is read from the game on each call. Off the main thread, and after the entity is gone, the last
 * handle seen is returned. So it is when another entity has taken the UUID (or the wrapper was
 * copied to one by {@code Entity#restoreFrom}): as on Paper, a wrapper keeps to its own entity,
 * and {@code getHandle()} never answers an object of another type.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftEntity extends ErisEntity implements RetainedWrapper {

    /** As in CraftBukkit: the server that created this entity. */
    protected final CraftServer server;

    // The declared type of the class's getHandle(), which an answer must be an instance of.
    private static final ClassValue<Class<?>> HANDLE_TYPE =
            new ClassValue<>() {
                @Override
                protected Class<?> computeValue(Class<?> wrapper) {
                    try {
                        return wrapper.getMethod("getHandle").getReturnType();
                    } catch (NoSuchMethodException e) {
                        throw new IllegalStateException(e);
                    }
                }
            };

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
        if (current != null && (current == lastHandle || isOwn(current))) {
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
        Entity held = (Entity) gameEntity;
        if (held != lastHandle && isOwn(held)) {
            lastHandle = held;
        }
    }

    /** Whether the object is of the entity type this wrapper was made for, and of its class. */
    private boolean isOwn(Entity candidate) {
        return HANDLE_TYPE.get(getClass()).isInstance(candidate)
                && EntityType.getKey(candidate.getType())
                        .toString()
                        .equals(entityBridge().typeKey());
    }

    /** As Paper: the handle without any validity check. */
    public Entity getHandleRaw() {
        return getHandle();
    }
}
