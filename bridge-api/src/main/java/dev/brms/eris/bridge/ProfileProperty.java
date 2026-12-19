// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;

/**
 * A game profile property such as {@code textures}.
 *
 * @param name the property name
 * @param value the value
 * @param signature the Mojang signature, empty when unsigned
 */
public record ProfileProperty(String name, String value, Optional<String> signature) {

    public ProfileProperty {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(value, "value");
        Objects.requireNonNull(signature, "signature");
    }
}
