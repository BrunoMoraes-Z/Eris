// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.craftbukkit;

import dev.brms.eris.bridge.ChunkBridge;
import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.bridge.GameBridge;
import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.bridge.WorldBridge;
import dev.brms.eris.mc1211.paper.CraftFacade;
import dev.brms.eris.mc1211.paper.ErisChunk;
import dev.brms.eris.mc1211.paper.ErisServer;
import dev.brms.eris.mc1211.paper.ErisWorld;
import net.minecraft.server.MinecraftServer;
import org.bukkit.craftbukkit.CraftChunk;
import org.bukkit.craftbukkit.CraftServer;
import org.bukkit.craftbukkit.CraftWorld;
import org.bukkit.craftbukkit.entity.CraftEntity;
import org.bukkit.craftbukkit.entity.CraftLivingEntity;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;

/**
 * The service the Paper binding finds on the facade loader (ADR-012): the factory of the Craft*
 * classes. The binding calls it instead of creating the plain Eris objects, so {@code instanceof
 * CraftPlayer} and {@code instanceof CraftEntity} hold and there is still one wrapper per live
 * player, world and entity.
 */
public final class CraftFacadeImpl implements CraftFacade {

    /** Called by {@code ServiceLoader}. */
    public CraftFacadeImpl() {}

    @Override
    public ErisServer newServer(GameBridge bridge, Object serverHandle) {
        return new CraftServer(bridge, this, (MinecraftServer) serverHandle);
    }

    @Override
    public Player newPlayer(ErisServer server, PlayerBridge player) {
        return new CraftPlayer((CraftServer) server, player);
    }

    @Override
    public ErisWorld newWorld(ErisServer server, WorldBridge world) {
        return new CraftWorld(server, world);
    }

    @Override
    public ErisChunk newChunk(ErisServer server, ChunkBridge chunk) {
        return new CraftChunk(server, chunk);
    }

    @Override
    public Entity newEntity(ErisServer server, EntityBridge entity) {
        return new CraftEntity((CraftServer) server, entity);
    }

    @Override
    public LivingEntity newLivingEntity(ErisServer server, LivingEntityBridge entity) {
        return new CraftLivingEntity((CraftServer) server, entity);
    }

    @Override
    public Entity newItemEntity(ErisServer server, EntityBridge entity) {
        return new org.bukkit.craftbukkit.entity.CraftItem((CraftServer) server, entity);
    }
}
