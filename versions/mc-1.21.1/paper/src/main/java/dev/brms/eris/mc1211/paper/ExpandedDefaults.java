// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.bukkit.permissions.Permission;
import org.bukkit.plugin.PluginManager;

/**
 * What the default permissions give a non-operator and an operator, children expanded as {@code
 * PermissibleBase#recalculatePermissions} and {@code calculateChildPermissions} do it: a child with
 * a false value inverts for the whole subtree, names are lower-cased and the last value wins
 * (ADR-014, Amendment D.3.6). Immutable.
 *
 * <p>Besides the final value each name keeps the set of values any path gives it, because a
 * permission plugin may resolve a conflict between two default parents in another order than Bukkit
 * does (Amendment D.4).
 */
record ExpandedDefaults(long version, Map<String, Integer> others, Map<String, Integer> operators) {

    private static final int CAN_BE_FALSE = 1;
    private static final int CAN_BE_TRUE = 2;
    private static final int IS_TRUE = 4;

    static final ExpandedDefaults EMPTY = new ExpandedDefaults(0, Map.of(), Map.of());

    static ExpandedDefaults of(long version, PluginManager manager) {
        return new ExpandedDefaults(version, expand(manager, false), expand(manager, true));
    }

    /** The value Bukkit gives {@code name} (lower case) by default, or null when none. */
    Boolean value(boolean op, String name) {
        Integer bits = half(op).get(name);
        return bits == null ? null : (bits & IS_TRUE) != 0;
    }

    /** Whether some default permission path gives {@code name} (lower case) this value. */
    boolean canGive(boolean op, String name, boolean value) {
        Integer bits = half(op).get(name);
        return bits != null && (bits & (value ? CAN_BE_TRUE : CAN_BE_FALSE)) != 0;
    }

    /** Whether some default permission path leads to {@code name} (lower case). */
    boolean reaches(String name) {
        return others.containsKey(name) || operators.containsKey(name);
    }

    /** Adds the names whose final value differs from {@code other}'s. */
    void differences(ExpandedDefaults other, Set<String> out) {
        for (boolean op : new boolean[] {false, true}) {
            for (String name : half(op).keySet()) {
                if (!java.util.Objects.equals(value(op, name), other.value(op, name))) {
                    out.add(name);
                }
            }
            for (String name : other.half(op).keySet()) {
                if (!half(op).containsKey(name)) {
                    out.add(name);
                }
            }
        }
    }

    private Map<String, Integer> half(boolean op) {
        return op ? operators : others;
    }

    private static Map<String, Integer> expand(PluginManager manager, boolean op) {
        Map<String, Integer> out = new HashMap<>();
        Set<String> path = new HashSet<>();
        for (Object root : manager.getDefaultPermissions(op)) {
            Permission permission = (Permission) root;
            String name = permission.getName().toLowerCase(Locale.ROOT);
            put(out, name, true);
            path.add(name);
            children(manager, permission.getChildren(), false, out, path);
            path.remove(name);
        }
        return Map.copyOf(out);
    }

    private static void children(
            PluginManager manager,
            Map<String, Boolean> children,
            boolean invert,
            Map<String, Integer> out,
            Set<String> path) {
        for (Map.Entry<String, Boolean> child : children.entrySet()) {
            String name = child.getKey().toLowerCase(Locale.ROOT);
            boolean value = child.getValue() ^ invert;
            put(out, name, value);
            Permission known = manager.getPermission(child.getKey());
            // The path stops a cycle; a name reached again elsewhere is expanded again, as Bukkit
            // does, so that the last value wins.
            if (known != null && path.add(name)) {
                children(manager, known.getChildren(), !value, out, path);
                path.remove(name);
            }
        }
    }

    private static void put(Map<String, Integer> out, String name, boolean value) {
        int seen = out.getOrDefault(name, 0) & (CAN_BE_FALSE | CAN_BE_TRUE);
        out.put(name, seen | (value ? CAN_BE_TRUE | IS_TRUE : CAN_BE_FALSE));
    }
}
