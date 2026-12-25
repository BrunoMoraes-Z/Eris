// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/** How the number of a score is drawn (ADR-058). */
public sealed interface ScoreNumberFormat {

    /** Draws no number. */
    record Blank() implements ScoreNumberFormat {}

    /**
     * Draws the number in a style.
     *
     * @param styleJson a Minecraft JSON component with empty text that carries the style
     */
    record Styled(String styleJson) implements ScoreNumberFormat {
        public Styled {
            Objects.requireNonNull(styleJson, "styleJson");
        }
    }

    /**
     * Draws a fixed text instead of the number.
     *
     * @param componentJson the text as a Minecraft JSON component
     */
    record Fixed(String componentJson) implements ScoreNumberFormat {
        public Fixed {
            Objects.requireNonNull(componentJson, "componentJson");
        }
    }
}
