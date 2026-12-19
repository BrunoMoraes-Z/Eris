// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * The resolution rule of ADR-014, as pure logic: walk the providers in order, the first answer that
 * is not {@link Tri#UNDEFINED} wins, so an explicit {@code FALSE} from an earlier provider beats a
 * {@code TRUE} from a later one.
 *
 * @param order the provider families in priority order, no duplicates
 */
public record PermissionOrder(List<ProviderKind> order) {

    /** Order for plugin-owned nodes, the default of {@code [permissions]} in {@code eris.toml}. */
    public static final PermissionOrder FOR_PLUGIN_NODES =
            new PermissionOrder(
                    List.of(ProviderKind.PLUGIN, ProviderKind.MOD, ProviderKind.DEFAULT));

    /** Order for mod-owned nodes. */
    public static final PermissionOrder FOR_MOD_NODES =
            new PermissionOrder(
                    List.of(ProviderKind.MOD, ProviderKind.PLUGIN, ProviderKind.DEFAULT));

    public PermissionOrder {
        order = List.copyOf(order);
        if (order.size() != Set.copyOf(order).size()) {
            throw new IllegalArgumentException("duplicate provider kind in " + order);
        }
    }

    /** Resolves one question; {@code answers} gives the answer of a provider family. */
    public Tri resolve(Function<ProviderKind, Tri> answers) {
        Objects.requireNonNull(answers, "answers");
        for (ProviderKind kind : order) {
            Tri answer = answers.apply(kind);
            if (answer != null && answer.isDefined()) {
                return answer;
            }
        }
        return Tri.UNDEFINED;
    }

    /** Convenience for tests and callers holding one provider per family. */
    public Tri resolve(
            UUID subject, String node, Function<ProviderKind, PermissionProvider> providers) {
        return resolve(kind -> {
            PermissionProvider provider = providers.apply(kind);
            return provider == null ? Tri.UNDEFINED : provider.check(subject, node);
        });
    }
}
