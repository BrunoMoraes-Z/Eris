// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.util.Objects;

/** Validation of server-directory-relative paths written with forward slashes. */
final class RelativePaths {

    private RelativePaths() {}

    /**
     * Returns {@code path} if it is a relative, normalised, forward-slash path that cannot escape
     * the server directory.
     */
    static String require(String name, String path) {
        Objects.requireNonNull(path, name);
        if (path.isBlank()
                || path.startsWith("/")
                || path.contains("\\")
                || path.contains(":")
                || path.endsWith("/")) {
            throw new IllegalArgumentException(name + " is not a relative path: '" + path + "'");
        }
        for (String segment : path.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".") || segment.equals("..")) {
                throw new IllegalArgumentException(
                        name
                                + " must be normalised and stay inside the server directory: '"
                                + path
                                + "'");
            }
        }
        return path;
    }
}
