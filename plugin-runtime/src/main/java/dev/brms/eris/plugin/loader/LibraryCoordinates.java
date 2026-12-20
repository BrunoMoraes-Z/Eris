// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

/**
 * Safe-path checks for Maven coordinates (ADR-026, hardening beyond Paper). Maven Resolver 1.9.18
 * builds the local file name of an artifact by plain concatenation, {@code groupId.replace('.',
 * '/') + '/' + artifactId + '/' + baseVersion + '/' + artifactId-version[-classifier].extension}
 * ({@code DefaultLocalPathComposer#getPathForArtifact}), with no validation, so a coordinate such
 * as {@code ..:..:x} (or a transitive one a POM names) could point outside the cache. Paper does
 * not check this; Eris does, for declared libraries, loader dependencies and POM-derived artifacts.
 */
public final class LibraryCoordinates {

    private LibraryCoordinates() {}

    /**
     * @param field the part's name, for the message ({@code groupId}, {@code version}, ...)
     * @param value the part; empty is allowed (extension and classifier may be empty)
     * @throws IllegalArgumentException when the part could leave or confuse a directory
     */
    public static void requireSafe(String field, String value) {
        if (value == null) {
            return;
        }
        if (value.contains("..")
                || value.indexOf('/') >= 0
                || value.indexOf('\\') >= 0
                || value.indexOf(':') >= 0) {
            throw new IllegalArgumentException(
                    "Unsafe "
                            + field
                            + " '"
                            + printable(value)
                            + "': it must not contain '..', '/', '\\' or ':'");
        }
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (c < 0x20 || c == 0x7f) {
                throw new IllegalArgumentException(
                        "Unsafe "
                                + field
                                + " '"
                                + printable(value)
                                + "': it contains a control character");
            }
        }
    }

    /** Checks the five parts of an artifact. */
    public static void requireSafe(
            String groupId,
            String artifactId,
            String version,
            String classifier,
            String extension) {
        requireSafe("groupId", groupId);
        requireSafe("artifactId", artifactId);
        requireSafe("version", version);
        requireSafe("classifier", classifier);
        requireSafe("extension", extension);
    }

    /**
     * Checks a {@code groupId:artifactId[:extension[:classifier]]:version} string that already
     * matched the coordinate pattern.
     */
    public static void requireSafeCoordinate(String coordinate) {
        String[] parts = coordinate.split(":", -1);
        String[] names = {"groupId", "artifactId", "extension", "classifier"};
        for (int i = 0; i < parts.length; i++) {
            String field = i == parts.length - 1 ? "version" : names[Math.min(i, names.length - 1)];
            requireSafe(field, parts[i]);
        }
    }

    private static String printable(String value) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < value.length() && i < 80; i++) {
            char c = value.charAt(i);
            out.append(c < 0x20 || c == 0x7f ? '?' : c);
        }
        return out.toString();
    }
}
