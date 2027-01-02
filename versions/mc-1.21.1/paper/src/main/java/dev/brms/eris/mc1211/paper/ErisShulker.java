// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedShulker;

/**
 * A shulker (ADR-071 W2). Its colour is not carried by the bridge: the read throws and the write is
 * ignored with one warning.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisShulker extends UnsupportedShulker {

    private final ErisServer server;

    public ErisShulker(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    @Override
    public void setColor(org.bukkit.DyeColor value) {
        server.objects().ignoreWrite("Shulker#setColor");
    }
}
