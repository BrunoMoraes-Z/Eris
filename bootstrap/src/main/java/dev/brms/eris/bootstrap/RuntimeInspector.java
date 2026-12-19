// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.Checksum;
import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.Lock;
import dev.brms.eris.bootstrap.core.LockJson;
import dev.brms.eris.bootstrap.core.PinnedComponent;
import dev.brms.eris.bootstrap.core.PrepareState;
import dev.brms.eris.bootstrap.core.ReleaseManifest;
import dev.brms.eris.bootstrap.core.json.JsonException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

/** Reads the disk: the lock, the state of the files it covers, and measures new locks. */
final class RuntimeInspector {

    /** How hard to look at locked files. */
    enum Mode {
        /** Size and modification time; a file whose time changed is re-hashed. */
        FAST,
        /** Always hash. */
        FULL
    }

    private final ServerDirectory server;
    private final ContentCache cache;
    private final Clock clock;

    RuntimeInspector(ServerDirectory server, ContentCache cache, Clock clock) {
        this.server = server;
        this.cache = cache;
        this.clock = clock;
    }

    PrepareState inspect(ReleaseManifest release, Mode mode) {
        Optional<Lock> lock = readLock();
        Set<String> missing = ConcurrentHashMap.newKeySet();
        Set<String> modified = ConcurrentHashMap.newKeySet();
        lock.ifPresent(value ->
                value.files().parallelStream()
                        .forEach(file -> check(file, mode, missing, modified)));
        Set<String> cached = new HashSet<>();
        for (PinnedComponent component : release.components()) {
            if (cache.has(component)) {
                cached.add(component.id());
            }
        }
        // The installer also downloads libraries and the version manifest, which are not pinned or
        // cached yet, so --offline is never safe to pass. Revisit when libraries are pinned.
        return new PrepareState(lock, missing, modified, cached, false);
    }

    private void check(Lock.LockedFile file, Mode mode, Set<String> missing, Set<String> modified) {
        Path path = server.resolve(file.path());
        try {
            if (!Files.isRegularFile(path)) {
                missing.add(file.path());
                return;
            }
            if (Files.size(path) != file.size()) {
                modified.add(file.path());
                return;
            }
            boolean sameTime = Files.getLastModifiedTime(path).toMillis() == file.modifiedMillis();
            if (mode == Mode.FULL || !sameTime) {
                if (!FileHasher.hash(path, Checksum.Algorithm.SHA256).equals(file.sha256())) {
                    modified.add(file.path());
                }
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot inspect " + path, e);
        }
    }

    Optional<Lock> readLock() {
        Path file = server.lockFile();
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try {
            return Optional.of(LockJson.parse(Files.readString(file, StandardCharsets.UTF_8)));
        } catch (JsonException e) {
            throw new ErisException.ChecksumMismatch(
                    "The lock file "
                            + file
                            + " is damaged ("
                            + e.getMessage()
                            + "). Delete it to"
                            + " prepare the runtime again.");
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
    }

    /** Hashes everything under the release's tracked roots and writes {@code .eris/lock.json}. */
    Lock recordLock(ReleaseManifest release, List<String> roots) {
        List<Path> files = new java.util.ArrayList<>();
        for (String root : roots) {
            Path path = server.resolve(root);
            if (Files.isDirectory(path)) {
                try (Stream<Path> walk = Files.walk(path)) {
                    walk.filter(Files::isRegularFile).forEach(files::add);
                } catch (IOException e) {
                    throw new UncheckedIOException("Cannot walk " + path, e);
                }
            } else if (Files.isRegularFile(path)) {
                files.add(path);
            } else {
                throw new ErisException.InstallerFailed(
                        "The installer did not produce '" + root + "'", null);
            }
        }
        List<Lock.LockedFile> entries =
                files.parallelStream()
                        .map(this::measure)
                        .sorted(Comparator.comparing(Lock.LockedFile::path))
                        .toList();
        Lock lock = new Lock(release.fingerprint(), clock.instant(), entries);
        writeLock(lock);
        return lock;
    }

    private Lock.LockedFile measure(Path file) {
        try {
            String relative = server.root().relativize(file.toAbsolutePath()).toString();
            return new Lock.LockedFile(
                    relative.replace('\\', '/'),
                    Files.size(file),
                    Files.getLastModifiedTime(file).toMillis(),
                    FileHasher.hash(file, Checksum.Algorithm.SHA256));
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot measure " + file, e);
        }
    }

    private void writeLock(Lock lock) {
        Path target = server.lockFile();
        try {
            Files.createDirectories(target.getParent());
            Path temp = target.resolveSibling("lock.json.tmp");
            Files.writeString(temp, LockJson.write(lock), StandardCharsets.UTF_8);
            Files.move(
                    temp,
                    target,
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + target, e);
        }
    }
}
