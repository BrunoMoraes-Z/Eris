// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A villager is about to change its profession. Main thread; a handler must not retain the
 * instance.
 */
public final class ProfessionChange {

    /** Why. */
    public enum Reason {
        LOSING_JOB,
        EMPLOYED
    }

    private final EntityBridge villager;
    private String professionKey;
    private final Reason reason;
    private boolean cancelled;

    public ProfessionChange(EntityBridge villager, String professionKey, Reason reason) {
        this.villager = Objects.requireNonNull(villager, "villager");
        this.professionKey = Objects.requireNonNull(professionKey, "professionKey");
        this.reason = Objects.requireNonNull(reason, "reason");
    }

    public EntityBridge villager() {
        return villager;
    }

    public String professionKey() {
        return professionKey;
    }

    public void professionKey(String professionKey) {
        this.professionKey = Objects.requireNonNull(professionKey, "professionKey");
    }

    public Reason reason() {
        return reason;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
