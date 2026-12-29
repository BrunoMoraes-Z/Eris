// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * The crack shown on a block is about to change. Main thread; a handler must not retain the
 * instance.
 */
public record BreakProgress(BlockRef block, Optional<EntityBridge> entity, float progress) {

    public BreakProgress {
        Objects.requireNonNull(block, "block");
        Objects.requireNonNull(entity, "entity");
    }
}
