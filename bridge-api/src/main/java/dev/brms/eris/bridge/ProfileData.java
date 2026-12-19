// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * An immutable game profile.
 *
 * @param uuid the profile id
 * @param name the profile name, empty when unknown
 * @param properties the properties, possibly empty
 */
public record ProfileData(UUID uuid, String name, List<ProfileProperty> properties) {

    public ProfileData {
        Objects.requireNonNull(uuid, "uuid");
        name = name == null ? "" : name;
        properties = List.copyOf(Objects.requireNonNull(properties, "properties"));
    }
}
