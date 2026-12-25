// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/** Duck interface added to {@code Entity} by {@code EntityPluginDataMixin} (ADR-019). */
public interface EntityPluginDataCarrier {

    /** The holder, {@code null} until the entity has plugin data. */
    EntityPluginData eris$pluginData();

    void eris$pluginData(EntityPluginData data);
}
