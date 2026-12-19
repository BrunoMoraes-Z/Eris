// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.descriptor;

import java.util.List;

/**
 * A command declared in the descriptor. Absent text fields are empty strings.
 *
 * @param name the command name
 * @param description description, or empty
 * @param usage usage text, or empty
 * @param aliases alternative names
 * @param permission required permission, or empty
 * @param permissionMessage message shown when the permission is missing, or empty
 */
public record CommandSpec(
        String name,
        String description,
        String usage,
        List<String> aliases,
        String permission,
        String permissionMessage) {

    public CommandSpec {
        aliases = List.copyOf(aliases);
    }
}
