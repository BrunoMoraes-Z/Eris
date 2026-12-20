// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;

/**
 * The text of a sign block entity: four lines for each side, each a JSON text component in the
 * game's form (so colours and styles survive), and whether the sign is waxed.
 *
 * @param frontJson the four front lines
 * @param backJson the four back lines
 * @param waxed whether the sign is waxed (cannot be edited)
 */
public record SignText(List<String> frontJson, List<String> backJson, boolean waxed) {

    public SignText {
        if (frontJson.size() != 4 || backJson.size() != 4) {
            throw new IllegalArgumentException("A sign has four lines on each side");
        }
        frontJson = List.copyOf(frontJson);
        backJson = List.copyOf(backJson);
    }
}
