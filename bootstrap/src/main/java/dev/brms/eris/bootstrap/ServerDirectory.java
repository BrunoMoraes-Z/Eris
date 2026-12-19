// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import java.nio.file.Files;
import java.nio.file.Path;

/** The server directory and the Eris files inside it (ARCHITECTURE section 7.3). */
record ServerDirectory(Path root) {

    ServerDirectory {
        root = root.toAbsolutePath().normalize();
    }

    Path erisDir() {
        return root.resolve(".eris");
    }

    Path cacheDir() {
        return erisDir().resolve("cache");
    }

    Path lockFile() {
        return erisDir().resolve("lock.json");
    }

    Path resolve(String relativePath) {
        return root.resolve(relativePath);
    }

    /** The working directory is the server directory; it must exist and be writable. */
    void requireUsable() {
        if (!Files.isDirectory(root)) {
            throw new ErisException.InvalidServerDirectory(
                    "The working directory is not a directory: " + root);
        }
        if (!Files.isWritable(root)) {
            throw new ErisException.InvalidServerDirectory(
                    "The server directory is not writable: "
                            + root
                            + ". Run Eris from the directory that holds (or will hold) the"
                            + " server files.");
        }
    }
}
