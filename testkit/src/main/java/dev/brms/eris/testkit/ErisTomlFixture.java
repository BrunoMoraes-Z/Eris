// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Seeds {@code eris.toml} of a test server (ADR-032). The system tests set plugin switches, grants
 * and library settings through the tables of this one file; this class is the only place that
 * writes the text, so the tests do not repeat it. It sets keys in a table the file already has (the
 * strict profile writes {@code [spark]}, a server that has started has the whole template) or
 * appends a new table, and keeps the rest of the file as it is.
 */
public final class ErisTomlFixture {

    private ErisTomlFixture() {}

    /**
     * Sets {@code key = value} lines in {@code [table]} of the server's {@code eris.toml}. A key
     * the table already has is replaced: Eris turns the automatic grants off for a duplicate
     * (ADR-036 D4).
     *
     * @param serverDirectory the server root
     * @param table the table name, for example {@code plugins}
     * @param lines complete {@code key = value} lines; build values with {@link #string} and {@link
     *     #stringList}
     */
    public static void put(Path serverDirectory, String table, String... lines) throws IOException {
        Path file = serverDirectory.resolve("eris.toml");
        List<String> text =
                new ArrayList<>(
                        Files.isRegularFile(file)
                                ? Files.readAllLines(file, StandardCharsets.UTF_8)
                                : List.of());
        String header = "[" + table + "]";
        int at = -1;
        for (int i = 0; i < text.size(); i++) {
            if (text.get(i).strip().equals(header)) {
                at = i;
                break;
            }
        }
        if (at < 0) {
            if (!text.isEmpty()) {
                text.add("");
            }
            text.add(header);
            text.addAll(List.of(lines));
        } else {
            for (String line : lines) {
                removeKey(text, at + 1, key(line));
            }
            text.addAll(at + 1, List.of(lines));
        }
        Files.writeString(file, String.join("\n", text) + "\n", StandardCharsets.UTF_8);
    }

    private static String key(String line) {
        int equals = line.indexOf('=');
        return equals < 0 ? "" : line.substring(0, equals).strip();
    }

    /** Removes {@code key} from the table that starts at {@code from}; comments stay. */
    private static void removeKey(List<String> text, int from, String key) {
        for (int i = from; i < text.size() && !text.get(i).strip().startsWith("["); i++) {
            if (!text.get(i).strip().startsWith("#") && key(text.get(i)).equals(key)) {
                String value = text.get(i).substring(text.get(i).indexOf('=') + 1).strip();
                if (value.startsWith("[") && !value.contains("]")) {
                    throw new IllegalStateException("multi-line value of " + key);
                }
                text.remove(i);
                return;
            }
        }
    }

    /** Grants the plugins Minecraft access: {@code [plugins] nms-plugins}. */
    public static void grantNms(Path serverDirectory, String... plugins) throws IOException {
        put(serverDirectory, "plugins", "nms-plugins = " + stringList(plugins));
    }

    /**
     * Never grants the plugins Minecraft access, whatever auto mode finds: {@code [plugins]
     * nms-deny}.
     */
    public static void denyNms(Path serverDirectory, String... plugins) throws IOException {
        put(serverDirectory, "plugins", "nms-deny = " + stringList(plugins));
    }

    /** Tells the plugins that the server is Paper: {@code [plugins] paper-identity} (ADR-035). */
    public static void paperIdentity(Path serverDirectory, String... plugins) throws IOException {
        put(serverDirectory, "plugins", "paper-identity = " + stringList(plugins));
    }

    /** A TOML literal string, which needs no escaping of a backslash. */
    public static String string(String value) {
        if (value.indexOf('\'') >= 0 || value.indexOf('\n') >= 0) {
            return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
        }
        return "'" + value + "'";
    }

    /** A TOML array of strings. */
    public static String stringList(String... values) {
        List<String> items = new ArrayList<>();
        for (String value : values) {
            items.add(string(value));
        }
        return "[" + String.join(", ", items) + "]";
    }
}
