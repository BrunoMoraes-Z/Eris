// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** The settings a client reports. Main thread; a handler must not retain the instance. */
public record ClientOptions(
        String locale,
        int viewDistance,
        ChatMode chat,
        boolean chatColors,
        int skinParts,
        boolean leftHanded,
        boolean listed,
        boolean textFiltering) {

    /** Which chat the client shows. */
    public enum ChatMode {
        FULL,
        SYSTEM,
        HIDDEN
    }

    public ClientOptions {
        Objects.requireNonNull(locale, "locale");
        Objects.requireNonNull(chat, "chat");
    }
}
