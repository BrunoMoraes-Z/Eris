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

    /** The largest entry (descriptor or manifest) an implementation reads, in bytes. */
    int MAX_ENTRY_BYTES = 4 * 1024 * 1024;

    /** The largest nested jar an implementation holds in memory, in bytes. */
    int MAX_NESTED_JAR_BYTES = 64 * 1024 * 1024;

    /**
     * File names of the jars FML would load: directly inside the folder, whose name ends in {@code
     * .jar} in any letter case. Sorted by lower-case name. Empty when the folder does not exist.
     *
     * @throws IOException if the folder cannot be listed
     */
    List<String> jarNames() throws IOException;

    /**
     * The UTF-8 text of an entry of a jar, or of a jar nested in it (JarInJar).
     *
     * @param nested entry paths of the nested jars to open, outermost first; empty for the jar
     *     itself
     * @return the text, or empty when there is no such entry
     * @throws IOException if a jar cannot be read as a zip file, or the entry (or a nested jar)
     *     exceeds {@link #MAX_ENTRY_BYTES} ({@link #MAX_NESTED_JAR_BYTES}): reading is bounded, so
     *     a zip bomb or a huge descriptor is a failure, never an out-of-memory error
     */
    Optional<String> readText(String jarName, List<String> nested, String entry) throws IOException;

    /** As {@link #readText(String, List, String)} for the jar itself. */
    default Optional<String> readText(String jarName, String entry) throws IOException {
        return readText(jarName, List.of(), entry);
    }
}
