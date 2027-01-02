// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

/** What the orb Mixin gives the bridge (ADR-071 G3). */
public interface ExperienceOrbData {

    int eris$count();

    void eris$count(int count);

    /** A plugin wrote the value: one the game's format cannot hold is saved beside it. */
    void eris$keepValue();

    /** Whether a plugin wrote the value of this orb. */
    boolean eris$valueWritten();
}
