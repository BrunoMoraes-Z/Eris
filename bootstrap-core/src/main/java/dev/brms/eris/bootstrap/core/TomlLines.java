// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

/** The few TOML line operations the bootstrap needs, without a parser dependency. */
final class TomlLines {

    private TomlLines() {}

    /** Removes a trailing {@code # comment}, ignoring a {@code #} inside a quoted string. */
    static String stripComment(String line) {
        char quote = 0;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (quote != 0) {
                if (c == '\\' && quote == '"') {
                    i++;
                } else if (c == quote) {
                    quote = 0;
                }
            } else if (c == '"' || c == '\'') {
                quote = c;
            } else if (c == '#') {
                return line.substring(0, i);
            }
        }
        return line;
    }

    /** The content of a basic ({@code "}) or literal ({@code '}) string, or null. */
    static String stringValue(String value) {
        String v = value.strip();
        if (v.length() >= 2
                && (v.charAt(0) == '"' || v.charAt(0) == '\'')
                && v.charAt(v.length() - 1) == v.charAt(0)) {
            return v.substring(1, v.length() - 1);
        }
        return null;
    }
}
