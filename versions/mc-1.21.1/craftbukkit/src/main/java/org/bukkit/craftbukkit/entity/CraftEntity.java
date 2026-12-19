// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit.entity;

import dev.brms.eris.bridge.PlayerBridge;
import dev.brms.eris.mc1211.paper.ErisPlayer;
import net.minecraft.world.entity.Entity;
import org.bukkit.craftbukkit.CraftServer;

/**
 * Root of the facade's entity classes (ADR-012). Shape debt, to be reworked with the entity
 * contracts (M2): Java has single inheritance, so until the Paper binding has an entity base of its
 * own this chain ({@code CraftEntity}, {@code CraftLivingEntity}, {@code CraftHumanEntity}, {@code
 * CraftPlayer}) stands on {@code ErisPlayer}. It keeps {@code instanceof} and {@code getHandle()}
 * casts of plugins working for players, which is all N1 covers.
 */
@SuppressWarnings({"unchecked", "deprecation"}) // erased stubs inherited from the binding
public abstract class CraftEntity extends ErisPlayer {

    /** As in CraftBukkit: the server that created this entity. */
    protected final CraftServer server;

    protected CraftEntity(CraftServer server, PlayerBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    /** The Minecraft entity behind this wrapper. */
    public abstract Entity getHandle();
}
