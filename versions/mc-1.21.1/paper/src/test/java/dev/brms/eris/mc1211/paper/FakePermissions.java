// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.PermissionDefaults;
import dev.brms.eris.bridge.PermissionNodeSpec;
import dev.brms.eris.bridge.PermissionOrder;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.PermissionsBridge;
import dev.brms.eris.bridge.ProviderKind;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An in-memory {@link PermissionsBridge} that resolves with the real {@link PermissionOrder} and
 * {@link PermissionDefaults}, so tests exercise the contract semantics and not a stub. Mod-side
 * answers are injected with {@link #mod}.
 */
final class FakePermissions implements PermissionsBridge {

    private final Map<String, PermissionNodeSpec> nodes = new ConcurrentHashMap<>();
    private final Map<ProviderKind, List<PermissionProvider>> providers = new ConcurrentHashMap<>();
    private final Set<UUID> ops = ConcurrentHashMap.newKeySet();
    final AtomicInteger invalidations = new AtomicInteger();
    // A queue: a test registers tens of thousands of nodes, each invalidating every player.
    final java.util.Queue<UUID> invalidated = new java.util.concurrent.ConcurrentLinkedQueue<>();

    /** What a mod-side system (FTB Ranks style) says: explicit answers by node. */
    final Map<String, Tri> mod = new ConcurrentHashMap<>();

    FakePermissions() {
        for (ProviderKind kind : ProviderKind.values()) {
            providers.put(kind, new CopyOnWriteArrayList<>());
        }
        providers
                .get(ProviderKind.DEFAULT)
                .add((subject, node) ->
                        PermissionDefaults.answer(
                                Optional.ofNullable(nodes.get(node)), ops.contains(subject)));
        providers
                .get(ProviderKind.MOD)
                .add((subject, node) -> mod.getOrDefault(node, Tri.UNDEFINED));
    }

    @Override
    public Tri check(UUID subject, String node) {
        Optional<PermissionNodeSpec> spec = Optional.ofNullable(nodes.get(node));
        PermissionOrder order =
                PermissionDefaults.orderFor(
                        spec, PermissionOrder.FOR_PLUGIN_NODES, PermissionOrder.FOR_MOD_NODES);
        return order.resolve(subject, node, providers::get);
    }

    @Override
    public Tri checkExplicit(UUID subject, String node) {
        Optional<PermissionNodeSpec> spec = Optional.ofNullable(nodes.get(node));
        PermissionOrder order =
                PermissionDefaults.orderFor(
                        spec, PermissionOrder.FOR_PLUGIN_NODES, PermissionOrder.FOR_MOD_NODES);
        return order.resolve(
                subject,
                node,
                kind -> kind == ProviderKind.DEFAULT ? List.of() : providers.get(kind));
    }

    @Override
    public Tri checkKind(ProviderKind kind, UUID subject, String node) {
        for (PermissionProvider provider : providers.get(kind)) {
            Tri answer = provider.check(subject, node);
            if (answer.isDefined()) {
                return answer;
            }
        }
        return Tri.UNDEFINED;
    }

    @Override
    public boolean isOp(UUID subject) {
        return ops.contains(subject);
    }

    @Override
    public void setOp(UUID subject, boolean op) {
        if (op) {
            ops.add(subject);
        } else {
            ops.remove(subject);
        }
    }

    @Override
    public void registerNode(PermissionNodeSpec spec) {
        nodes.put(spec.node(), spec);
    }

    @Override
    public void unregisterNode(String node) {
        nodes.remove(node);
    }

    @Override
    public Optional<PermissionNodeSpec> node(String node) {
        return Optional.ofNullable(nodes.get(node));
    }

    @Override
    public Collection<PermissionNodeSpec> nodes() {
        return List.copyOf(nodes.values());
    }

    @Override
    public Subscription addProvider(ProviderKind kind, PermissionProvider provider) {
        providers.get(kind).add(provider);
        return () -> providers.get(kind).remove(provider);
    }

    @Override
    public void invalidate(UUID subject) {
        invalidations.incrementAndGet();
        invalidated.add(subject);
    }
}
