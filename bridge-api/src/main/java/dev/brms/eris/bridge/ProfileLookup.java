// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/** A name is looked up (ADR-070), on the thread that makes the lookup. */
public final class ProfileLookup {

    private final Phase phase;
    private final String name;
    private Optional<ProfileData> answer;

    public ProfileLookup(Phase phase, String name, Optional<ProfileData> answer) {
        this.phase = Objects.requireNonNull(phase, "phase");
        this.name = Objects.requireNonNull(name, "name");
        this.answer = Objects.requireNonNull(answer, "answer");
    }

    public Phase phase() {
        return phase;
    }

    public String name() {
        return name;
    }

    public Optional<ProfileData> answer() {
        return answer;
    }

    /** Answers the lookup so that no request is sent. Ignored after the lookup. */
    public void answer(Optional<ProfileData> answer) {
        Objects.requireNonNull(answer, "answer");
        if (phase == Phase.BEFORE) {
            this.answer = answer;
        }
    }
}
