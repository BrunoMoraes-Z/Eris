// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.ErisWorld;
import net.minecraft.server.level.ServerLevel;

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
     * The game's level for this world right now, null when it is not loaded. Unlike {@link
     * #getHandle()} it never answers with a remembered handle and never throws.
     */
    Object liveHandle() {
        return bridge().nativeHandle();
    }

    /** As the bridge: block coordinates, only a loaded chunk, server thread. */
    void setBiomeCell(int x, int y, int z, String biomeKey) {
        bridge().setBiome(x, y, z, biomeKey);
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
