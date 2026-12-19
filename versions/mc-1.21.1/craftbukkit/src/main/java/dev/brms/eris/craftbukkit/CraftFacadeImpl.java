// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.CraftFacade;
import dev.brms.eris.mc1211.paper.ErisPlayer;
import dev.brms.eris.mc1211.paper.ErisServer;
import net.minecraft.server.MinecraftServer;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.entity.CraftPlayer;

/**
 * The service the Paper binding finds on the facade loader (ADR-012): the factory of the Craft*
 * classes. The binding calls it instead of creating {@code ErisServer} and {@code ErisPlayer}, so
 * {@code instanceof CraftPlayer} holds and there is still one wrapper per live player.
 */
public final class CraftFacadeImpl implements CraftFacade {

    /** Called by {@code ServiceLoader}. */
    public CraftFacadeImpl() {}

    @Override
    public ErisServer newServer(GameBridge bridge, Object serverHandle) {
        return new CraftServer(bridge, this, (MinecraftServer) serverHandle);
    }

    @Override
    public ErisPlayer newPlayer(ErisServer server, PlayerBridge player) {
        return new CraftPlayer((CraftServer) server, player);
    }
}
