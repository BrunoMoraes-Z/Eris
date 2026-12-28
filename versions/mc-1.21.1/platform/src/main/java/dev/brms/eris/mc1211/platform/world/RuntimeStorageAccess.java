// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.world;

import dev.brms.eris.bridge.WorldCreation;
import dev.brms.eris.bridge.WorldEnvironment;
import java.io.IOException;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.resources.ResourceKey;
import net.minecraft.util.DirectoryLock;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.LevelStorageSource;
import net.minecraft.world.level.validation.ForbiddenSymlinkInfo;

/**
 * The folder of one plugin world, {@code <container>/<name>}, with its own {@code session.lock},
 * laid out as Paper does (ADR-068 section 4): the chunks and saved data of a nether lie in {@code
 * DIM-1} and those of an end in {@code DIM1}.
 */
public final class RuntimeStorageAccess extends LevelStorageSource.LevelStorageAccess {

    /** The folders this JVM holds: a second lock on one would fail and leak a file handle. */
    private static final Set<Path> HELD = ConcurrentHashMap.newKeySet();

    private final Path folder;
    private final Path dimensionFolder;

    private RuntimeStorageAccess(
            LevelStorageSource source, String name, Path folder, WorldEnvironment environment)
            throws IOException {
        source.super(name, folder);
        this.folder = folder;
        this.dimensionFolder =
                switch (environment) {
                    case NETHER -> folder.resolve("DIM-1");
                    case THE_END -> folder.resolve("DIM1");
                    case NORMAL, CUSTOM -> folder;
                };
    }

    /** Creates the folder when needed and takes its lock. */
    static RuntimeStorageAccess open(
            Path container, String name, Path folder, WorldEnvironment environment)
            throws WorldRefusal {
        if (!HELD.add(folder)) {
            throw locked(folder, null);
        }
        boolean opened = false;
        try {
            LevelStorageSource source = LevelStorageSource.createDefault(container);
            if (Files.exists(folder)) {
                var links = source.getWorldDirValidator().validateDirectory(folder, true);
                if (!links.isEmpty()) {
                    throw new WorldRefusal(
                            WorldCreation.Reason.FAILED,
                            folder
                                    + " has symbolic links that allowed_symlinks.txt does not allow: "
                                    + links.stream()
                                            .map(ForbiddenSymlinkInfo::link)
                                            .map(Path::toString)
                                            .toList());
                }
            }
            // Asked first: taking a lock this JVM already holds leaks the open file.
            if (DirectoryLock.isLocked(folder)) {
                throw locked(folder, null);
            }
            RuntimeStorageAccess access =
                    new RuntimeStorageAccess(source, name, folder, environment);
            opened = true;
            return access;
        } catch (OverlappingFileLockException | DirectoryLock.LockException e) {
            throw locked(folder, e);
        } catch (IOException | RuntimeException e) {
            throw new WorldRefusal(
                    WorldCreation.Reason.FAILED, "The folder " + folder + " cannot be opened", e);
        } finally {
            if (!opened) {
                HELD.remove(folder);
            }
        }
    }

    private static WorldRefusal locked(Path folder, Throwable cause) {
        return new WorldRefusal(
                WorldCreation.Reason.LOCKED, "The folder " + folder + " is in use", cause);
    }

    public Path folder() {
        return folder;
    }

    /** One world, one dimension: whatever the key, its data lies in the same place. */
    @Override
    public Path getDimensionPath(ResourceKey<Level> dimension) {
        return dimensionFolder;
    }

    @Override
    public void close() throws IOException {
        try {
            super.close();
        } finally {
            HELD.remove(folder);
        }
    }
}
