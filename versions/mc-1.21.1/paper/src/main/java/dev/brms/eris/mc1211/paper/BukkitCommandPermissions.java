// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.List;
import java.util.stream.Stream;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

/**
 * The permissions of Bukkit's own commands, with the defaults of Paper 1.21.1 ({@code
 * CommandPermissions}); the descriptions are Eris's. Without a declaration every one of them would
 * be an operator default.
 */
final class BukkitCommandPermissions {

    private static final String TOP = "craftbukkit"; // Paper's DefaultPermissions.ROOT
    private static final String ROOT = "bukkit.command";
    private static final String PREFIX = ROOT + ".";

    private static final List<String> EVERYONE = List.of("help", "plugins", "version");
    private static final List<String> OPERATORS = List.of("reload");

    private BukkitCommandPermissions() {}

    /** Every declared name, the two parents included. */
    static List<String> names() {
        return Stream.concat(
                        Stream.of(TOP, ROOT),
                        Stream.concat(EVERYONE.stream(), OPERATORS.stream())
                                .map(name -> PREFIX + name))
                .toList();
    }

    /** Declares the tree. A name that is already defined keeps that definition. */
    static void register(ErisServer server) {
        List<Permission> leaves =
                Stream.concat(
                                EVERYONE.stream()
                                        .map(name -> command(name, PermissionDefault.TRUE)),
                                OPERATORS.stream().map(name -> command(name, PermissionDefault.OP)))
                        .toList();
        server.erisPluginManager()
                .addCorePermissions(
                        new Permission(TOP, "All CraftBukkit utilities and commands"),
                        new Permission(ROOT, "All Bukkit commands"),
                        leaves);
    }

    private static Permission command(String name, PermissionDefault value) {
        return new Permission(PREFIX + name, "Allows the use of /" + name, value);
    }
}
