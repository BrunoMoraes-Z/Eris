// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;

/** A glow item frame (ADR-039): {@code GlowItemFrame} adds no member to {@code ItemFrame}. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisGlowItemFrame extends ErisItemFrame implements org.bukkit.entity.GlowItemFrame {

    public ErisGlowItemFrame(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
