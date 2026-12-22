// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

/**
 * Operator semantics (Bukkit and LuckPerms behaviour): an explicit {@code FALSE} from a PLUGIN or
 * MOD provider beats operator status; operators are protected only against the absence of answers,
 * because {@link ProviderKind#DEFAULT} is always last and answers for every node (see {@link
 * PermissionDefaults}).
 *
 * <p>The resolution rule of ADR-014, as pure logic: walk the providers in order, the first answer
 * that is not {@link Tri#UNDEFINED} wins, so an explicit {@code FALSE} from an earlier provider
 * beats a {@code TRUE} from a later one.
 *
 * @param order the provider families in priority order, no duplicates
 */
public record PermissionOrder(List<ProviderKind> order) {

    /** Order for plugin-owned nodes, the default of {@code [permissions]} in {@code eris.toml}. */
    public static final PermissionOrder FOR_PLUGIN_NODES =
            new PermissionOrder(
                    List.of(ProviderKind.PLUGIN, ProviderKind.MOD, ProviderKind.DEFAULT));

    /**
     * Order for mod-owned nodes. The same as for plugin-owned ones: when a permission plugin and a
     * permission mod both have an opinion, the plugin governs (owner decision 2026-12-22, ADR-014
     * Amendment D). A plugin that has no opinion answers {@link Tri#UNDEFINED}, so the mod decides.
     */
    public static final PermissionOrder FOR_MOD_NODES =
            new PermissionOrder(
                    List.of(ProviderKind.PLUGIN, ProviderKind.MOD, ProviderKind.DEFAULT));

    /**
     * Normalises the order: {@link ProviderKind#DEFAULT} is removed wherever it appears and
     * appended last, so a configuration that omits it can never leave operators without answers.
     * Duplicate kinds are rejected.
     */
    public PermissionOrder {
        List<ProviderKind> kinds = new ArrayList<>();
        for (ProviderKind kind : order) {
            if (kind != ProviderKind.DEFAULT) {
                kinds.add(kind);
            }
        }
        if (kinds.size() != Set.copyOf(kinds).size()) {
            throw new IllegalArgumentException("duplicate provider kind in " + order);
        }
        kinds.add(ProviderKind.DEFAULT);
        order = List.copyOf(kinds);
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

    /** Several providers per family: registration order inside a family, first defined wins. */
    public Tri resolve(
            UUID subject, String node, Function<ProviderKind, List<PermissionProvider>> providers) {
        return resolve(kind -> {
            List<PermissionProvider> list = providers.apply(kind);
            if (list != null) {
                for (PermissionProvider provider : list) {
                    if (provider == null) {
                        continue;
                    }
                    Tri answer = provider.check(subject, node);
                    if (answer != null && answer.isDefined()) {
                        return answer;
                    }
                }
            }
            return Tri.UNDEFINED;
        });
    }

    /**
     * Like {@link #resolve(UUID, String, Function)} but skips {@link ProviderKind#DEFAULT}, so the
     * result is {@link Tri#UNDEFINED} unless a MOD or PLUGIN provider answered.
     */
    public Tri resolveExplicit(
            UUID subject, String node, Function<ProviderKind, List<PermissionProvider>> providers) {
        return resolve(
                subject, node, kind -> kind == ProviderKind.DEFAULT ? null : providers.apply(kind));
    }
}
