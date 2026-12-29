// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;

/** A lingering cloud is about to act. Main thread; a handler must not retain the instance. */
public final class CloudApply {

    private final EntityBridge cloud;
    private List<LivingEntityBridge> targets;
    private boolean cancelled;

    public CloudApply(EntityBridge cloud, List<LivingEntityBridge> targets) {
        this.cloud = Objects.requireNonNull(cloud, "cloud");
        this.targets = List.copyOf(targets);
    }

    public EntityBridge cloud() {
        return cloud;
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
