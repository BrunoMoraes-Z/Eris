// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * A ban-list entry.
 *
 * @param target the banned name or IP
 * @param reason the reason, possibly empty
 * @param source who issued it
 * @param created when it was created
 * @param expires when it ends, empty for a permanent ban
 */
public record BanEntry(
        String target, String reason, String source, Instant created, Optional<Instant> expires) {

    public BanEntry {
        Objects.requireNonNull(target, "target");
        reason = reason == null ? "" : reason;
        source = source == null ? "" : source;
        Objects.requireNonNull(created, "created");
        Objects.requireNonNull(expires, "expires");
    }
}
