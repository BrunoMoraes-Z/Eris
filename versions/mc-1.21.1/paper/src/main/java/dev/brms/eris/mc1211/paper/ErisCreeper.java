// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.LivingEntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedCreeper;

/**
 * A creeper, which {@code CreeperPowerEvent} demands by type (ADR-050). The bridge carries none of
 * its state. Reads of the fuse and radius answer neutrally and it reads as not ignited ({@code
 * NeutralReads}); its charge and igniter throw: a protection asks the igniter of a {@code
 * CreeperIgniteEvent} who did it, and "nobody" would be wrong. Setting the charge is ignored.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisCreeper extends UnsupportedCreeper {

    private final ErisServer server;

    public ErisCreeper(ErisServer server, LivingEntityBridge bridge) {
        super(server, bridge);
        this.server = server;
    }

    /** No contract: EssentialsX sets it on a creeper it just spawned, which stays uncharged. */
    @Override
    public void setPowered(boolean powered) {
        server.objects().ignoreWrite("Creeper#setPowered");
    }
}
