// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.perms;

import org.bukkit.permissions.PermissibleBase;
import org.bukkit.permissions.ServerOperator;

/**
 * Fixture: a permissible a plugin could swap into a player (as LuckPerms does) that fails on every
 * question, to prove that a failing plugin cannot break a permission check that comes from a mod.
 */
public final class ThrowingPermissible extends PermissibleBase {

    public ThrowingPermissible(ServerOperator operator) {
        super(operator);
    }

    @Override
    public boolean hasPermission(String name) {
        throw new IllegalStateException("fixture permissible failure");
    }

    @Override
    public boolean isPermissionSet(String name) {
        throw new IllegalStateException("fixture permissible failure");
    }
}
