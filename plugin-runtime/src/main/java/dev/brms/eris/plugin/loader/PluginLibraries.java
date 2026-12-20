// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.loader;

import java.nio.file.Path;
import java.util.List;

/**
 * Resolves the libraries a plugin declares ({@code libraries:} of {@code plugin.yml}, ADR-026) to
 * jar files on disk. The runtime knows only this port: the Maven resolver and its network behaviour
 * live in the Paper binding, in the plugin layer, so the game layer never loads them.
 *
 * <p>Called on the thread that loads plugins, during boot, never from a tick. A failure fails the
 * plugin that asked and nothing else.
 */
public interface PluginLibraries {

    /**
     * Resolves {@code coordinates} and their transitive dependencies.
     *
     * @param plugin the plugin name, for messages
     * @param coordinates {@code groupId:artifactId[:extension[:classifier]]:version} each
     * @param repositories where to look; empty means the default (Maven Central, or the operator's
     *     mirror)
     * @return the jars in resolution order (each coordinate followed by what it needs)
     * @throws LibraryResolutionException when an artifact cannot be found, verified or downloaded
     */
    List<Path> resolve(
            String plugin, List<String> coordinates, List<LibraryRepository> repositories)
            throws LibraryResolutionException;
}
