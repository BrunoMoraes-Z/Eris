// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.mc1211.paper.CraftFacade;
import dev.brms.eris.mc1211.paper.ErisServer;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.dedicated.DedicatedPlayerList;
import net.minecraft.server.dedicated.DedicatedServer;

/**
 * The {@code Server} of a server with the CraftBukkit facade (ADR-012). Plugins cast {@code
 * Bukkit.getServer()} to this class and call {@link #getServer()} or {@link #getHandle()}; the
 * signatures are those of Paper 1.21.1 ({@code javap} of {@code CraftServer} in the Paper
 * 1.21.1-133 server jar: {@code DedicatedServer getServer()}, {@code DedicatedPlayerList
 * getHandle()}).
 *
 * <p>Everything else is the Eris implementation it extends. Paper declares the class {@code final};
 * so does this one.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public final class CraftServer extends ErisServer {

    private final MinecraftServer console;

    /**
     * @param console the live server (a {@code DedicatedServer} on a dedicated server)
     */
    public CraftServer(GameBridge bridge, CraftFacade facade, MinecraftServer console) {
        super(bridge, facade);
        this.console = console;
    }

    /**
     * The player list, as Paper returns it.
     *
     * @throws ClassCastException on a server that is not dedicated (never a plugin host)
     */
    public DedicatedPlayerList getHandle() {
        return (DedicatedPlayerList) console.getPlayerList();
    }

    /**
     * The Minecraft server, as Paper returns it.
     *
     * @throws ClassCastException on a server that is not dedicated (never a plugin host)
     */
    public DedicatedServer getServer() {
        return (DedicatedServer) console;
    }
}
