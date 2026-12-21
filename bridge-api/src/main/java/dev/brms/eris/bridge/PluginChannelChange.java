// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A client registered or unregistered one plugin channel (ADR-037). One event per channel. Fired on
 * the main thread, for every channel the client names, including channels no plugin listens on (as
 * Paper's {@code PlayerRegisterChannelEvent} does).
 *
 * @param player the client's player
 * @param channel the wire channel id
 * @param registered true for {@code minecraft:register}, false for {@code minecraft:unregister}
 */
public record PluginChannelChange(PlayerBridge player, String channel, boolean registered) {

    public PluginChannelChange {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(channel, "channel");
    }
}
