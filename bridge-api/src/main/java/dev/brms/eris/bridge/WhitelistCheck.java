// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A login is checked against the whitelist (ADR-070). {@link #allowed()} and the message are
 * writable.
 */
public final class WhitelistCheck {

    private final ProfileData profile;
    private final boolean enabled;
    private final boolean operator;
    private boolean allowed;
    private String messageJson;

    public WhitelistCheck(
            ProfileData profile,
            boolean enabled,
            boolean operator,
            boolean allowed,
            String messageJson) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.enabled = enabled;
        this.operator = operator;
        this.allowed = allowed;
        this.messageJson = messageJson;
    }

    public ProfileData profile() {
        return profile;
    }

    public boolean enabled() {
        return enabled;
    }

    public boolean operator() {
        return operator;
    }

    public boolean allowed() {
        return allowed;
    }

    public void allowed(boolean allowed) {
        this.allowed = allowed;
    }

    /**
     * The refusal as component JSON; {@code null}: the game's own. There is no "edited" flag: the
     * platform compares with its own copy, and the binding writes back only what the plugin
     * changed, never a value that only went from JSON to a component and back.
     */
    public String messageJson() {
        return messageJson;
    }

    public void messageJson(String messageJson) {
        this.messageJson = messageJson;
    }
}
