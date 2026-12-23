// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedTNTPrimed;
import org.bukkit.Location;
import org.bukkit.entity.Entity;

/**
 * Primed TNT ({@code minecraft:tnt}). WorldGuard tests for this type to tell that a block broken by
 * an explosion has no member behind it: without it, TNT that lands in a region acts as if a member
 * had caused it.
 *
 * <p>Known differences from Paper: who lit it and where it started are not in the bridge, so {@link
 * #getSource()} and {@link #getOrigin()} answer null (both may be null on Paper too) and a member's
 * own TNT is judged like anybody's. Fuse, yield and block data throw.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisTntPrimed extends UnsupportedTNTPrimed {

    public ErisTntPrimed(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }

    @Override
    public Entity getSource() {
        return null;
    }

    @Override
    public Location getOrigin() {
        return null;
    }
}
