// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

/**
 * A plugin's libraries could not be resolved. The message follows Paper's ("Error resolving
 * libraries"); the cause names the artifact and the reason. Only the plugin that asked fails.
 */
public final class LibraryResolutionException extends Exception {

    private static final long serialVersionUID = 1L;

    public LibraryResolutionException(String message, Throwable cause) {
        super(message, cause);
    }

    public LibraryResolutionException(String message) {
        super(message);
    }
}
