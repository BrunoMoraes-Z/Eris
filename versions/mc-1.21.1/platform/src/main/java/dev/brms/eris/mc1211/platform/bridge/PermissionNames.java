// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.Locale;
import java.util.Optional;

/**
 * The name scheme that maps a plugin permission node to a NeoForge {@code PermissionNode} name
 * (ADR-014 point 4): the plugin node as written (lower case), split at the first dot into the
 * {@code (modID, nodeName)} pair of the public constructor so {@code getNodeName()} equals the
 * plugin string. A node without a dot gets the prefix {@link #NO_DOT_PREFIX}. Pure logic, no game
 * classes.
 */
final class PermissionNames {

    /** Prefix given to plugin nodes that contain no dot. */
    static final String NO_DOT_PREFIX = "bukkit.";

    /** The two parts of a NeoForge node name. */
    record Split(String modId, String nodeName) {
        String joined() {
            return modId + "." + nodeName;
        }
    }

    private PermissionNames() {}

    /**
     * The NeoForge name of a plugin node, or empty when the node cannot be mirrored (blank,
     * whitespace, a wildcard or an empty segment).
     */
    static Optional<Split> toNeoForge(String pluginNode) {
        if (pluginNode == null || pluginNode.isBlank()) {
            return Optional.empty();
        }
        String node = pluginNode.toLowerCase(Locale.ROOT);
        for (int i = 0; i < node.length(); i++) {
            char c = node.charAt(i);
            if (Character.isWhitespace(c) || c == '*') {
                return Optional.empty();
            }
        }
        String full = node.indexOf('.') < 0 ? NO_DOT_PREFIX + node : node;
        int dot = full.indexOf('.');
        String modId = full.substring(0, dot);
        String name = full.substring(dot + 1);
        if (modId.isEmpty() || name.isEmpty() || name.startsWith(".") || name.endsWith(".")) {
            return Optional.empty();
        }
        return Optional.of(new Split(modId, name));
    }
}
