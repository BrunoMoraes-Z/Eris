// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A living entity is about to be saved from death. It starts cancelled when it has no totem. The
 * platform does not ask at all when a mod already refused ({@code CommonHooks#onLivingUseTotem}
 * answered false). Main thread; a handler must not retain the instance.
 */
public final class Resurrect {

    private final LivingEntityBridge entity;
    private final Optional<Boolean> offHand;
    private boolean cancelled;

    public Resurrect(LivingEntityBridge entity, Optional<Boolean> offHand, boolean cancelled) {
        this.entity = Objects.requireNonNull(entity, "entity");
        this.offHand = Objects.requireNonNull(offHand, "offHand");
        this.cancelled = cancelled;
    }

    public LivingEntityBridge entity() {
        return entity;
    }

    /** The hand with the totem, empty without one. */
    public Optional<Boolean> offHand() {
        return offHand;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
