// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.graph;

import dev.brms.eris.plugin.descriptor.LoadOrder;
import dev.brms.eris.plugin.descriptor.PluginDependency;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.PriorityQueue;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * Orders plugins for loading.
 *
 * <p>Edges come from {@link LoadOrder}: {@code BEFORE} makes the dependency load first, {@code
 * AFTER} makes it load after the declaring plugin, {@code OMIT} adds none. A missing required
 * dependency, a duplicate name or a cycle rejects the plugin (and, transitively, every plugin that
 * requires a rejected one) instead of failing the whole plan. The order is deterministic: ties are
 * broken by plugin name.
 */
public final class DependencyGraph {

    private DependencyGraph() {}

    /** Plans the load order of {@code descriptors}. */
    public static LoadPlan plan(Collection<PluginDescriptor> descriptors) {
        return plan(descriptors, Set.of());
    }

    /**
     * Plans the load order of {@code descriptors}, where every name in {@code provided} counts as
     * present for {@code depend}/{@code softdepend} without being a plugin (ADR-021).
     */
    public static LoadPlan plan(Collection<PluginDescriptor> descriptors, Set<String> provided) {
        Map<String, String> rejected = new LinkedHashMap<>();
        Map<String, PluginDescriptor> byName = new TreeMap<>();
        for (PluginDescriptor d : descriptors) {
            if (byName.putIfAbsent(d.name(), d) != null) {
                rejected.put(d.name(), "duplicate plugin name " + d.name());
            }
        }

        while (true) {
            // Resolve names, including names a plugin provides, against the surviving plugins.
            Map<String, String> resolve = new HashMap<>();
            for (PluginDescriptor d : byName.values()) {
                resolve.put(d.name(), d.name());
            }
            for (PluginDescriptor d : byName.values()) {
                for (String alias : d.provides()) {
                    resolve.putIfAbsent(alias, d.name());
                }
            }

            boolean changed = rejectMissingRequired(byName, resolve, provided, rejected);
            if (changed) {
                continue;
            }

            Map<String, Set<String>> after = new TreeMap<>(); // plugin -> plugins that must follow
            Map<String, Integer> inDegree = new TreeMap<>();
            for (String name : byName.keySet()) {
                after.put(name, new TreeSet<>());
                inDegree.put(name, 0);
            }
            for (PluginDescriptor d : byName.values()) {
                for (PluginDependency dep : d.dependencies()) {
                    String target = resolve.get(dep.name());
                    // A provided name has no node, hence no edge.
                    if (target == null || target.equals(d.name()) || dep.load() == LoadOrder.OMIT) {
                        continue;
                    }
                    String first = dep.load() == LoadOrder.BEFORE ? target : d.name();
                    String second = dep.load() == LoadOrder.BEFORE ? d.name() : target;
                    if (after.get(first).add(second)) {
                        inDegree.merge(second, 1, Integer::sum);
                    }
                }
            }

            PriorityQueue<String> ready = new PriorityQueue<>();
            inDegree.forEach((n, deg) -> {
                if (deg == 0) {
                    ready.add(n);
                }
            });
            List<PluginDescriptor> order = new ArrayList<>();
            while (!ready.isEmpty()) {
                String next = ready.poll();
                order.add(byName.get(next));
                for (String follower : after.get(next)) {
                    if (inDegree.merge(follower, -1, Integer::sum) == 0) {
                        ready.add(follower);
                    }
                }
            }
            if (order.size() == byName.size()) {
                return new LoadPlan(order, rejected);
            }

            Set<String> done = new HashSet<>();
            order.forEach(d -> done.add(d.name()));
            Set<String> stuck = new TreeSet<>(byName.keySet());
            stuck.removeAll(done);
            Set<String> onCycle = cycleMembers(stuck, after);
            for (String name : onCycle) {
                rejected.put(name, "dependency cycle: " + describeCycle(name, after, onCycle));
                byName.remove(name);
            }
        }
    }

    private static boolean rejectMissingRequired(
            Map<String, PluginDescriptor> byName,
            Map<String, String> resolve,
            Set<String> provided,
            Map<String, String> rejected) {
        boolean changed = false;
        for (PluginDescriptor d : new ArrayList<>(byName.values())) {
            for (PluginDependency dep : d.dependencies()) {
                if (dep.required()
                        && !resolve.containsKey(dep.name())
                        && !provided.contains(dep.name())) {
                    String reason =
                            rejected.containsKey(dep.name())
                                    ? "required dependency " + dep.name() + " cannot load"
                                    : "missing required dependency " + dep.name();
                    rejected.put(d.name(), reason);
                    byName.remove(d.name());
                    changed = true;
                    break;
                }
            }
        }
        return changed;
    }

    /** Nodes of {@code stuck} that can reach themselves through {@code after}. */
    private static Set<String> cycleMembers(Set<String> stuck, Map<String, Set<String>> after) {
        Set<String> members = new TreeSet<>();
        for (String start : stuck) {
            Set<String> seen = new HashSet<>();
            Deque<String> stack = new ArrayDeque<>();
            stack.push(start);
            boolean cyclic = false;
            while (!stack.isEmpty() && !cyclic) {
                for (String next : after.get(stack.pop())) {
                    if (next.equals(start)) {
                        cyclic = true;
                        break;
                    }
                    if (stuck.contains(next) && seen.add(next)) {
                        stack.push(next);
                    }
                }
            }
            if (cyclic) {
                members.add(start);
            }
        }
        return members;
    }

    private static String describeCycle(
            String start, Map<String, Set<String>> after, Set<String> members) {
        List<String> path = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        String current = start;
        path.add(current);
        while (true) {
            String next = null;
            for (String candidate : after.get(current)) {
                if (candidate.equals(start) && path.size() > 1) {
                    next = candidate;
                    break;
                }
                if (members.contains(candidate) && !visited.contains(candidate)) {
                    next = candidate;
                    break;
                }
            }
            if (next == null) {
                next = start;
            }
            path.add(next);
            if (next.equals(start)) {
                return String.join(" -> ", path);
            }
            visited.add(next);
            current = next;
        }
    }
}
