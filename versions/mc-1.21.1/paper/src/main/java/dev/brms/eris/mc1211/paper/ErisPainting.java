// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedPainting;

/** A painting (ADR-039). Its art is not in the bridge. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisPainting extends UnsupportedPainting {

    public ErisPainting(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
