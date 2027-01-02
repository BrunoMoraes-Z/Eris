// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedTrident;

/**
 * A {@code Trident}, so that the {@code instanceof} checks of plugins hold on the projectile
 * events. Its item, pickup, damage, loyalty and glint throw until the bridge carries them: a plugin
 * that saves a trident must not be handed a plain one. Some other reads answer ({@code
 * NeutralReads}).
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public final class ErisTrident extends UnsupportedTrident {

    public ErisTrident(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
