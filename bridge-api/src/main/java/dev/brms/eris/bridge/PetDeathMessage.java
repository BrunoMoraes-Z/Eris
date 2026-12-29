// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * An owner is about to be told that a pet died. Main thread; a handler must not retain the
 * instance.
 */
public final class PetDeathMessage {

    private final EntityBridge pet;
    private String messageJson;
    private boolean cancelled;

    public PetDeathMessage(EntityBridge pet, String messageJson) {
        this.pet = Objects.requireNonNull(pet, "pet");
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
    }

    public EntityBridge pet() {
        return pet;
    }

    public String messageJson() {
        return messageJson;
    }

    public void messageJson(String messageJson) {
        this.messageJson = Objects.requireNonNull(messageJson, "messageJson");
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
