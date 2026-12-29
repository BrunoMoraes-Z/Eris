// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A client sent other settings. Main thread; a handler must not retain the instance. */
public record ClientOptionsChange(
        PlayerBridge player, ClientOptions previous, ClientOptions current) {

    public ClientOptionsChange {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(previous, "previous");
        Objects.requireNonNull(current, "current");
    }
}
