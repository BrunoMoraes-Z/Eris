// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.ErisWorld;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import org.bukkit.util.BoundingBox;

/**
 * The {@code World} of a server with the CraftBukkit facade (ADR-012). Plugins cast a {@code World}
 * to this class and call {@link #getHandle()}, which returns the live {@code ServerLevel} (Paper
 * 1.21.1: {@code public ServerLevel getHandle()}, verified with {@code javap}).
 *
 * <p>Everything else is the Eris implementation it extends. The handle is read from the game on
 * each call, because a world can be unloaded and loaded again; off the main thread, and after the
 * world unloaded, the last handle seen is returned (Paper's object keeps its level for life).
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public class CraftWorld extends ErisWorld {

    private volatile ServerLevel lastHandle;

    public CraftWorld(ErisServer server, WorldBridge bridge) {
        super(server, bridge);
    }

    @Override
    protected org.bukkit.block.Block newBlock(int x, int y, int z) {
        return new org.bukkit.craftbukkit.block.CraftBlock(erisServer(), this, x, y, z);
    }

    /**
     * Paper's {@code CraftWorld#getNearbyEntities(BoundingBox, Predicate)}: the level's own search,
     * so mod entities answer with their real boxes. Known difference: the parts of a multipart
     * entity (the ender dragon's) have no wrapper in Eris and are left out.
     */
    @Override
    @SuppressWarnings("rawtypes")
    protected Collection<org.bukkit.entity.Entity> nearbyEntities(
            BoundingBox box, Predicate filter) {
        AABB area =
                new AABB(
                        box.getMinX(),
                        box.getMinY(),
                        box.getMinZ(),
                        box.getMaxX(),
                        box.getMaxY(),
                        box.getMaxZ());
        List<org.bukkit.entity.Entity> nearby = new ArrayList<>();
        for (Entity found : getHandle().getEntities((Entity) null, area, any -> true)) {
            org.bukkit.entity.Entity wrapper = getEntity(found.getUUID());
            if (wrapper != null && (filter == null || filter.test(wrapper))) {
                nearby.add(wrapper);
            }
        }
        return nearby;
    }

    /**
     * The game's level for this world right now, null when it is not loaded. Unlike {@link
     * #getHandle()} it never answers with a remembered handle and never throws.
     */
    Object liveHandle() {
        return bridge().nativeHandle();
    }

    /**
     * The live {@code ServerLevel}.
     *
     * @throws IllegalStateException when the world never was available to this object
     */
    public ServerLevel getHandle() {
        if (!erisServer().isPrimaryThread()) {
            ServerLevel cached = lastHandle;
            if (cached != null) {
                return cached;
            }
        }
        ServerLevel current = (ServerLevel) bridge().nativeHandle();
        if (current != null) {
            lastHandle = current;
            return current;
        }
        ServerLevel last = lastHandle;
        if (last == null) {
            throw new IllegalStateException("World " + getName() + " has no ServerLevel");
        }
        return last;
    }
}
