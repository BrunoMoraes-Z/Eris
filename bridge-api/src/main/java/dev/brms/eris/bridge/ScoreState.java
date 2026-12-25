// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A copy of one score (ADR-058).
 *
 * @param value the number
 * @param displayJson the display name as a Minecraft JSON component, if it has one of its own
 * @param format the number format, if it has one of its own that is not of a mod's type
 * @param locked whether {@code /trigger} is refused for it; scores start locked
 */
public record ScoreState(
        int value,
        Optional<String> displayJson,
        Optional<ScoreNumberFormat> format,
        boolean locked) {

    public ScoreState {
        Objects.requireNonNull(displayJson, "displayJson");
        Objects.requireNonNull(format, "format");
    }
}
