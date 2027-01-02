// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSheep;

/**
 * A sheep (ADR-071 W2). Its colour and fleece are not carried by the bridge: the reads throw and
 * the writes are ignored with one warning (EssentialsX's mob data).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisSheep extends UnsupportedSheep {

    private final ErisServer server;

    public ErisSheep(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    @Override
    public void setColor(org.bukkit.DyeColor value) {
        server.objects().ignoreWrite("Sheep#setColor");
    }

    @Override
    public void setSheared(boolean value) {
        server.objects().ignoreWrite("Sheep#setSheared");
    }
}
