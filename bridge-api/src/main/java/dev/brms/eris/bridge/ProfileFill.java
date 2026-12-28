// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** A profile is filled with its properties (ADR-070), on the thread that asks. */
public final class ProfileFill {

    private final Phase phase;
    private ProfileData profile;

    public ProfileFill(Phase phase, ProfileData profile) {
        this.phase = Objects.requireNonNull(phase, "phase");
        this.profile = Objects.requireNonNull(profile, "profile");
    }

    public Phase phase() {
        return phase;
    }

    public ProfileData profile() {
        return profile;
    }

    public void profile(ProfileData profile) {
        this.profile = Objects.requireNonNull(profile, "profile");
    }
}
