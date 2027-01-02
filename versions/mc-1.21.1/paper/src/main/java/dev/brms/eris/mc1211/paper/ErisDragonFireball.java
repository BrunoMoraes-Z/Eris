// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedDragonFireball;

/** A dragon's fireball, as {@link ErisLargeFireball} (ADR-071 W2). */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public class ErisDragonFireball extends UnsupportedDragonFireball {

    public ErisDragonFireball(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
