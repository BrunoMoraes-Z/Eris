// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.net.InetAddress;
import java.util.Objects;
import java.util.UUID;

/** A player's connection closed. Main thread; a handler must not retain the instance. */
public record ConnectionClosed(UUID uuid, String name, InetAddress address) {

    public ConnectionClosed {
        Objects.requireNonNull(uuid, "uuid");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(address, "address");
    }
}
