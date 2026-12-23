// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.EntityBridge;

/** A leash knot (ADR-039): {@code LeashHitch} adds no member to {@code Hanging}. */
@SuppressWarnings({"rawtypes", "unchecked", "deprecation", "removal", "this-escape"})
public class ErisLeashHitch extends ErisHanging implements org.bukkit.entity.LeashHitch {

    public ErisLeashHitch(ErisServer server, EntityBridge bridge) {
        super(server, bridge);
    }
}
