// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/** Duck interface added to {@code Entity} by {@code EntityPluginDataMixin} (ADR-019, 051, 059). */
public interface EntityPluginDataCarrier {

    /** The holder, {@code null} until the entity has plugin data. */
    EntityPluginData eris$pluginData();

    void eris$pluginData(EntityPluginData data);

    /** The origin, {@code null} while none was recorded or loaded. */
    EntityOriginData eris$origin();

    void eris$origin(EntityOriginData origin);

    /** The plugin wrapper this entity keeps alive, {@code null} while no plugin looked it up. */
    Object eris$wrapper();

    void eris$wrapper(Object wrapper);
}
