// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.meta.config.ErisConfigDefaults;
import dev.brms.eris.meta.config.ErisConfigFile;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Logger;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

/**
 * The {@code [permissions.nodes."name"]} tables of {@code eris.toml}, Paper's {@code
 * permissions.yml} (ADR-032 Amendment A.7). Each node goes through {@code
 * PluginManager#addPermission}, so it is a PLUGIN-owned node in the ADR-014 bridge. A node that is
 * already defined, by a plugin's plugin.yml or by a mod, keeps its owner and the entry is skipped
 * with one warning. {@code SimplePluginManager#addPermission} (Paper) throws {@code
 * IllegalArgumentException} for a duplicate; the code catches that too.
 */
final class ServerPermissions {

    private static final String PREFIX = ErisConfigDefaults.PERMISSIONS_NODES + ".";

    private ServerPermissions() {}

    /** Paper's {@code misc.load-permissions-yml-before-plugins}. */
    static boolean beforePlugins(ErisConfigFile config) {
        return config.getBoolean(
                ErisConfigDefaults.PERMISSIONS,
                "load-before-plugins",
                ErisConfigDefaults.PERMISSIONS_LOAD_BEFORE_PLUGINS);
    }

    /** The declared nodes in file order. A bad value is skipped with a warning. */
    static List<Permission> read(ErisConfigFile config, Logger logger) {
        Map<String, String> tables = new LinkedHashMap<>();
        for (String table : config.tableLines().keySet()) {
            if (!table.startsWith(PREFIX)) {
                continue;
            }
            String rest = table.substring(PREFIX.length());
            int end = segmentEnd(rest);
            if (end < 0) {
                continue;
            }
            String node = unquote(rest.substring(0, end));
            String tail = rest.substring(end);
            if (tail.isEmpty() || tail.equals(".children")) {
                tables.putIfAbsent(node, rest.substring(0, end));
            }
        }
        List<Permission> out = new ArrayList<>();
        for (Map.Entry<String, String> node : tables.entrySet()) {
            String table = PREFIX + node.getValue();
            String description = "";
            PermissionDefault def = PermissionDefault.OP;
            try {
                description = config.getString(table, "description", "");
                String text = config.getString(table, "default", "op");
                PermissionDefault parsed = PermissionDefault.getByName(text);
                if (parsed == null) {
                    logger.warning(
                            "[Eris] permissions.nodes."
                                    + node.getKey()
                                    + ": default must be \"true\", \"false\", \"op\" or"
                                    + " \"not op\", got \""
                                    + text
                                    + "\"; using \"op\"");
                } else {
                    def = parsed;
                }
            } catch (RuntimeException unreadable) {
                logger.warning("[Eris] permissions.nodes." + node.getKey() + ": " + unreadable);
            }
            Map<String, Boolean> children = new LinkedHashMap<>();
            String childTable = table + ".children";
            for (ErisConfigFile.Entry entry : config.entries()) {
                if (entry.table().equals(childTable)) {
                    try {
                        config.getBoolean(childTable, entry.key())
                                .ifPresent(value -> children.put(entry.key(), value));
                    } catch (ErisConfigFile.TypeMismatch wrong) {
                        logger.warning(
                                "[Eris] permissions.nodes."
                                        + node.getKey()
                                        + ".children."
                                        + entry.key()
                                        + " must be true or false");
                    }
                }
            }
            out.add(new Permission(node.getKey(), description, def, children));
        }
        return out;
    }

    /** Registers the nodes; returns how many were added. */
    static int register(ErisServer server, ErisConfigFile config, Logger logger) {
        int added = 0;
        for (Permission permission : read(config, logger)) {
            String name = permission.getName().toLowerCase(Locale.ROOT);
            if (server.getPluginManager().getPermission(name) != null
                    || server.permissionsOwnedByMod(name)) {
                logger.warning(
                        "[Eris] Permission "
                                + name
                                + " of eris.toml is already defined by a plugin or a mod; the"
                                + " entry is skipped");
                continue;
            }
            try {
                server.getPluginManager().addPermission(permission);
                added++;
            } catch (IllegalArgumentException duplicate) {
                logger.warning(
                        "[Eris] Permission " + name + " of eris.toml is already defined; skipped");
            }
        }
        return added;
    }

    /** Index just after the first segment of {@code rest}, or -1 when it is malformed. */
    private static int segmentEnd(String rest) {
        if (rest.isEmpty()) {
            return -1;
        }
        if (rest.charAt(0) != '"') {
            int dot = rest.indexOf('.');
            return dot < 0 ? rest.length() : dot;
        }
        for (int i = 1; i < rest.length(); i++) {
            char c = rest.charAt(i);
            if (c == '\\') {
                i++;
            } else if (c == '"') {
                return i + 1;
            }
        }
        return -1;
    }

    /** A canonical segment: bare, or a TOML basic string with {@code \\} and {@code \"}. */
    private static String unquote(String segment) {
        if (segment.length() < 2 || segment.charAt(0) != '"') {
            return segment;
        }
        StringBuilder out = new StringBuilder();
        for (int i = 1; i < segment.length() - 1; i++) {
            char c = segment.charAt(i);
            if (c == '\\' && i + 1 < segment.length() - 1) {
                char next = segment.charAt(++i);
                out.append(
                        switch (next) {
                            case 'n' -> '\n';
                            case 't' -> '\t';
                            case 'r' -> '\r';
                            default -> next;
                        });
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }
}
