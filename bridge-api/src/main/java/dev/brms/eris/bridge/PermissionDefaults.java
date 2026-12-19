// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Optional;

/**
 * The contract of the {@link ProviderKind#DEFAULT} provider and the owner lookup, as pure logic.
 */
public final class PermissionDefaults {

    private PermissionDefaults() {}

    /**
     * What DEFAULT answers. A registered node follows its {@link PermissionDefault} evaluated with
     * {@code op}; an unregistered node is granted to operators only, like Bukkit. Never {@link
     * Tri#UNDEFINED}.
     */
    public static Tri answer(Optional<PermissionNodeSpec> spec, boolean op) {
        if (spec.isEmpty()) {
            return Tri.of(op);
        }
        return switch (spec.get().defaultValue()) {
            case TRUE -> Tri.TRUE;
            case FALSE -> Tri.FALSE;
            case OP -> Tri.of(op);
            case NOT_OP -> Tri.of(!op);
        };
    }

    /**
     * The order {@link PermissionsBridge#check} uses: {@code modNodes} for a MOD-owned node, {@code
     * pluginNodes} for a PLUGIN-owned or unregistered one.
     */
    public static PermissionOrder orderFor(
            Optional<PermissionNodeSpec> spec,
            PermissionOrder pluginNodes,
            PermissionOrder modNodes) {
        return spec.filter(s -> s.owner() == ProviderKind.MOD).isPresent() ? modNodes : pluginNodes;
    }
}
