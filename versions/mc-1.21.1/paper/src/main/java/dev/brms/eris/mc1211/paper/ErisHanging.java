// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;
import dev.brms.eris.mc1211.paper.generated.UnsupportedHanging;

/**
 * A block-attached entity (ADR-039): the base of frames, paintings and leash hitches, and the
 * wrapper of a mod's entity of that kind, which the API has no type for. Its facing is not in the
 * bridge, so the {@code Attachable} members throw. Public and non-final only so the CraftBukkit
 * facade can delegate to it.
 */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisHanging extends UnsupportedHanging {

    public ErisHanging(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
