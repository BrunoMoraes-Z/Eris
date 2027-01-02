// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A data pack the server knows (ADR-072); a mod's built-in pack is one too.
 *
 * @param name the game's id, such as {@code file/my_pack.zip}
 * @param titleJson its title, a JSON component
 * @param descriptionJson its description, a JSON component
 * @param compatibility the game's word for how it fits this version: {@code COMPATIBLE}, {@code
 *     TOO_OLD} or {@code TOO_NEW}
 * @param enabled whether it is in use
 * @param required whether it cannot be disabled
 */
public record DataPackInfo(
        String name,
        String titleJson,
        String descriptionJson,
        String compatibility,
        boolean enabled,
        boolean required) {
    public DataPackInfo {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(titleJson, "titleJson");
        Objects.requireNonNull(descriptionJson, "descriptionJson");
        Objects.requireNonNull(compatibility, "compatibility");
    }
}
