// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;

/**
 * A permission node known to the bridge.
 *
 * @param node the node name, for example {@code essentials.fly}; non-blank
 * @param description human-readable text, possibly empty
 * @param defaultValue the value when no provider answers
 * @param owner who registered it: {@link ProviderKind#PLUGIN} (plugin.yml or {@code
 *     registerPermission}) or {@link ProviderKind#MOD} (NeoForge node)
 */
public record PermissionNodeSpec(
        String node, String description, PermissionDefault defaultValue, ProviderKind owner) {

    public PermissionNodeSpec {
        Objects.requireNonNull(node, "node");
        if (node.isBlank()) {
            throw new IllegalArgumentException("node must not be blank");
        }
        description = description == null ? "" : description;
        Objects.requireNonNull(defaultValue, "defaultValue");
        Objects.requireNonNull(owner, "owner");
        if (owner == ProviderKind.DEFAULT) {
            throw new IllegalArgumentException("a node cannot be owned by DEFAULT");
        }
    }
}
