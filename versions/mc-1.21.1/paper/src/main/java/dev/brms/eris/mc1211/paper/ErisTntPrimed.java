// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedTNTPrimed;
import org.bukkit.entity.Entity;

/**
 * Primed TNT ({@code minecraft:tnt}). WorldGuard tests for this type and judges its explosion by
 * {@link #getSource()}: whoever lit it (ADR-039 section 5). Nothing is cached: the source is read
 * from the game on each call.
 *
 * <p>Known differences from Paper: {@code setSource}, fuse, yield and block data throw.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisTntPrimed extends UnsupportedTNTPrimed {

    private final ErisServer server;
    private final EntityBridge bridge;

    public ErisTntPrimed(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
        this.server = server;
        this.bridge = bridge;
    }

    @Override
    public Entity getSource() {
        return bridge.primedBy().map(owner -> server.objects().entity(owner)).orElse(null);
    }

    // What the bridge does not carry answers a neutral value: a read in a listener never throws.

    /** The game's explosion power. */
    @Override
    public float getYield() {
        return 4.0F;
    }

    @Override
    public boolean isIncendiary() {
        return false;
    }

    /** The fuse a primed TNT starts with; the bridge does not carry what is left. */
    @Override
    public int getFuseTicks() {
        return 80;
    }

    @Override
    public org.bukkit.block.data.BlockData getBlockData() {
        return org.bukkit.Material.TNT.createBlockData();
    }
}
