// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

/**
 * A remote Maven repository a library is resolved from.
 *
 * @param id the repository id (Maven Central is {@code central}); the resolver's local-repository
 *     markers record it, so an artifact is found offline only under the same id
 * @param url the base URL
 */
public record LibraryRepository(String id, String url) {

    /** The Maven Central id and URL Paper's {@code libraries:} loader uses. */
    public static final String CENTRAL_ID = "central";

    public static final String CENTRAL_URL = "https://repo.maven.apache.org/maven2";

    /** Maven Central, the repository of a {@code plugin.yml} {@code libraries:} list. */
    public static LibraryRepository central() {
        return new LibraryRepository(CENTRAL_ID, CENTRAL_URL);
    }
}
