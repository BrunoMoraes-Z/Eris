// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/**
 * The dragon's breath or fireball is about to act. Main thread; a handler must not retain the
 * instance.
 */
public final class DragonBreath {

    /** What happens; only {@code HIT} has targets. */
    public enum Kind {
        FLAME,
        SHOOT,
        HIT
    }

    private final EntityBridge source;
    private final Kind kind;
    private final EntityBridge other;
    private List<LivingEntityBridge> targets;
    private boolean cancelled;

    public DragonBreath(
            EntityBridge source, Kind kind, EntityBridge other, List<LivingEntityBridge> targets) {
        this.source = Objects.requireNonNull(source, "source");
        this.kind = Objects.requireNonNull(kind, "kind");
        this.other = Objects.requireNonNull(other, "other");
        this.targets = List.copyOf(targets);
    }

    /** The dragon; the fireball for {@code HIT}. */
    public EntityBridge source() {
        return source;
    }

    public Kind kind() {
        return kind;
    }

    /** The cloud; the fireball for {@code SHOOT}. */
    public EntityBridge other() {
        return other;
    }

    public List<LivingEntityBridge> targets() {
        return targets;
    }

    public void targets(List<LivingEntityBridge> targets) {
        this.targets = List.copyOf(targets);
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
