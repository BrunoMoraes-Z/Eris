// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.UUID;

/** A client answered about a resource pack. Main thread; a handler must not retain the instance. */
public record ResourcePackStatus(PlayerBridge player, UUID packId, Status status) {

    /** The client's answer. */
    public enum Status {
        SUCCESSFULLY_LOADED,
        DECLINED,
        FAILED_DOWNLOAD,
        ACCEPTED,
        DOWNLOADED,
        INVALID_URL,
        FAILED_RELOAD,
        DISCARDED
    }

    public ResourcePackStatus {
        Objects.requireNonNull(player, "player");
        Objects.requireNonNull(packId, "packId");
        Objects.requireNonNull(status, "status");
    }
}
