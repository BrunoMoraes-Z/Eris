// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedSpectralArrow;

/**
 * A {@code SpectralArrow}, so that the {@code instanceof} checks of plugins hold on the projectile events. What the interface adds to {@code Projectile}
 * throws until the bridge carries it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "cast"})
public final class ErisSpectralArrow extends UnsupportedSpectralArrow {

    public ErisSpectralArrow(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
