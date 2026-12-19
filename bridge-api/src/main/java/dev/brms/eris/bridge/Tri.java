// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/** A three-valued permission answer: an explicit grant, an explicit denial, or no opinion. */
public enum Tri {
    TRUE,
    FALSE,
    UNDEFINED;

    /** {@code TRUE} or {@code FALSE} for a definite boolean. */
    public static Tri of(boolean value) {
        return value ? TRUE : FALSE;
    }

    /** Whether this answer is {@code TRUE} or {@code FALSE}. */
    public boolean isDefined() {
        return this != UNDEFINED;
    }

    /** This answer, or {@code fallback} when it is {@link #UNDEFINED}. */
    public boolean orElse(boolean fallback) {
        return this == UNDEFINED ? fallback : this == TRUE;
    }

    /** This answer when defined, otherwise {@code other}. */
    public Tri or(Tri other) {
        return this == UNDEFINED ? other : this;
    }
}
