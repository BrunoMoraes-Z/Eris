// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.io.IOException;
import java.util.List;
import java.util.Optional;

/**
 * Port: read access to the {@code mods/} folder, as FML's {@code ModsFolderLocator} sees it (the
 * jar files directly inside it). Has a fake and a real (directory) implementation covered by one
 * contract suite.
 */
public interface ModsFolder {

    /**
     * File names of the jars FML would load: directly inside the folder, whose name ends in {@code
     * .jar} in any letter case. Sorted by lower-case name. Empty when the folder does not exist.
     *
     * @throws IOException if the folder cannot be listed
     */
    List<String> jarNames() throws IOException;

    /**
     * The UTF-8 text of an entry of a jar.
     *
     * @return the text, or empty when the jar has no such entry
     * @throws IOException if the jar cannot be read as a zip file
     */
    Optional<String> readText(String jarName, String entry) throws IOException;
}
