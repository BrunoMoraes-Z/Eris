// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.ServerOperator;

/**
 * A permissible a permission plugin swaps in, as scripted by a test: a node is "set" when the map
 * holds it, and an unset node answers the operator state (LuckPerms' operator processor). Public
 * because the test defines it again in a child of a plugin's class loader.
 */
public class ReplacedPermissible extends PermissibleBase {

    private final ServerOperator operator;
    private final Map<String, Boolean> set;
    private final List<String> calls;

    public ReplacedPermissible(
            ServerOperator operator, Map<String, Boolean> set, List<String> calls) {
        super(operator);
        this.operator = operator;
        this.set = set;
        this.calls = calls;
    }

    @Override
    public boolean isPermissionSet(String name) {
        return set.containsKey(name.toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean isPermissionSet(Permission permission) {
        return isPermissionSet(permission.getName());
    }

    @Override
    public boolean hasPermission(String name) {
        // No call list: the allocation test must measure Eris, not this script.
        if (calls != null) {
            calls.add("string " + name);
        }
        return set.getOrDefault(name.toLowerCase(Locale.ROOT), operator.isOp());
    }

    @Override
    public boolean hasPermission(Permission permission) {
        calls.add("object " + permission.getName());
        return set.getOrDefault(permission.getName().toLowerCase(Locale.ROOT), operator.isOp());
    }

    @Override
    public void recalculatePermissions() {
        // The superclass constructor calls this before the fields exist.
        if (calls != null) {
            calls.add("recalculate");
        }
    }
}
