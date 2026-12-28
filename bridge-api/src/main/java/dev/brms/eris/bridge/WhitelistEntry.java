// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A profile is about to be added to, or removed from, the whitelist (ADR-070). */
public final class WhitelistEntry {

    private final ProfileData profile;
    private final boolean added;
    private boolean cancelled;

    public WhitelistEntry(ProfileData profile, boolean added) {
        this.profile = Objects.requireNonNull(profile, "profile");
        this.added = added;
    }

    public ProfileData profile() {
        return profile;
    }

    public boolean added() {
        return added;
    }

    public boolean cancelled() {
        return cancelled;
    }

    public void cancelled(boolean cancelled) {
        this.cancelled = cancelled;
    }
}
