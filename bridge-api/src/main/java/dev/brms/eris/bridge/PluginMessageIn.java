// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A plugin message received from a client on a channel some plugin listens on (ADR-037). Fired on
 * the main thread. The data is at most 32767 bytes (Paper's inbound limit); the array is shared and
 * must not be modified.
 *
 * @param player the sender
 * @param channel the wire channel id ({@code namespace:path})
 * @param data the payload bytes
 */
public record PluginMessageIn(PlayerBridge player, String channel, byte[] data) {

    public PluginMessageIn {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(channel, "channel");
        Objects.requireNonNull(data, "data");
    }
}
