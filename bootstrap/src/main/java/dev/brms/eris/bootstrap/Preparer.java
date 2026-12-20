// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.Checksum;
import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.PinnedComponent;
import dev.brms.eris.bootstrap.core.PreparePlan;
import dev.brms.eris.bootstrap.core.PrepareStep;
import java.io.BufferedWriter;
import java.io.IOException;
import java.io.PrintStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.Semaphore;

/** Executes a {@link PreparePlan} against the ports. */
final class Preparer {

    /** At most this many simultaneous connections to one host. */
    static final int PER_HOST_LIMIT = 2;

    private final ServerDirectory server;
    private final ContentCache cache;
    private final ArtifactDownloader downloader;
    private final InstallerRunner installer;
    private final RuntimeInspector inspector;
    private final PrintStream out;

    Preparer(
            ServerDirectory server,
            ContentCache cache,
            ArtifactDownloader downloader,
            InstallerRunner installer,
            RuntimeInspector inspector,
            PrintStream out) {
        this.server = server;
        this.cache = cache;
        this.downloader = downloader;
        this.installer = installer;
        this.inspector = inspector;
        this.out = out;
    }

    void execute(PreparePlan plan) {
        List<PinnedComponent> downloads = new ArrayList<>();
        for (PrepareStep step : plan.steps()) {
            if (step instanceof PrepareStep.Download download) {
                downloads.add(download.component());
            }
        }
        downloadAll(downloads);
        for (PrepareStep step : plan.steps()) {
            switch (step) {
                case PrepareStep.Download ignored -> {
                    // Done above, in parallel.
                }
                case PrepareStep.Place place -> place(place.component());
                case PrepareStep.RunInstaller run -> runInstaller(run);
                case PrepareStep.RecordLock record -> {
                    out.println("[Eris] Recording the prepared runtime in .eris/lock.json");
                    inspector.recordLock(plan.release(), record.roots());
                }
            }
        }
    }

    /** Parallel downloads on virtual threads with a per-host connection limit. */
    private void downloadAll(List<PinnedComponent> components) {
        if (components.isEmpty()) {
            return;
        }
        Map<String, Semaphore> perHost = new HashMap<>();
        for (PinnedComponent component : components) {
            perHost.putIfAbsent(component.source().getHost(), new Semaphore(PER_HOST_LIMIT));
        }
        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (PinnedComponent component : components) {
                futures.add(
                        executor.submit(() -> {
                            Semaphore permit = perHost.get(component.source().getHost());
                            permit.acquire();
                            try {
                                download(component);
                            } finally {
                                permit.release();
                            }
                            return null;
                        }));
            }
            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (ExecutionException e) {
                    if (e.getCause() instanceof ErisException eris) {
                        throw eris;
                    }
                    throw new ErisException.NetworkFailure(
                            "Download failed: " + e.getCause(), e.getCause());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new ErisException.NetworkFailure("Download interrupted", e);
                }
            }
        }
    }

    private void download(PinnedComponent component) {
        out.println(
                "[Eris] Downloading "
                        + component.id()
                        + " ("
                        + component.size() / 1024 / 1024
                        + " MiB) from "
                        + component.source().getHost());
        Path temp = cache.newTempFile();
        try {
            downloader.download(component.source(), temp, component.size());
            verify(component, temp);
            cache.store(component, temp);
        } finally {
            try {
                Files.deleteIfExists(temp);
            } catch (IOException ignored) {
                // The stray file lives in the cache directory and is harmless.
            }
        }
    }

    /** Size, then hash; shared with the on-demand downloads (ADR-017). */
    static void verify(PinnedComponent component, Path file) {
        try {
            long size = Files.size(file);
            if (size != component.size()) {
                throw new ErisException.ChecksumMismatch(
                        component.id()
                                + " has the wrong size: expected "
                                + component.size()
                                + " bytes, got "
                                + size);
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot read " + file, e);
        }
        Checksum actual = FileHasher.hash(file, component.checksum().algorithm());
        if (!actual.equals(component.checksum())) {
            throw new ErisException.ChecksumMismatch(
                    component.id()
                            + " does not match its pinned hash: expected "
                            + component.checksum()
                            + ", got "
                            + actual);
        }
    }

    private void place(PinnedComponent component) {
        Path source = cache.pathOf(component);
        Path target = server.resolve(component.relativePath());
        if (!Files.isRegularFile(source)) {
            throw new ErisException.NetworkFailure(
                    component.id() + " is not in the cache and was not downloaded", null);
        }
        try {
            verify(component, source);
        } catch (ErisException.ChecksumMismatch e) {
            cache.evict(component); // Never keep a corrupted cache entry.
            throw e;
        }
        try {
            if (Files.isRegularFile(target)
                    && Files.size(target) == component.size()
                    && FileHasher.hash(target, component.checksum().algorithm())
                            .equals(component.checksum())) {
                return;
            }
            Files.createDirectories(target.getParent());
            Path temp = target.resolveSibling(target.getFileName() + ".eris-tmp");
            Files.copy(source, temp, StandardCopyOption.REPLACE_EXISTING);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot place " + target, e);
        }
    }

    private void runInstaller(PrepareStep.RunInstaller run) {
        out.println("[Eris] Installing NeoForge (first start; this takes a minute or two)");
        Path log = server.erisDir().resolve("installer").resolve("install.log");
        try {
            Files.createDirectories(log.getParent());
            try (BufferedWriter writer = Files.newBufferedWriter(log, StandardCharsets.UTF_8)) {
                installer.run(
                        server.resolve(run.installer().relativePath()),
                        server.root(),
                        run.offline(),
                        line -> {
                            try {
                                writer.write(line);
                                writer.newLine();
                            } catch (IOException e) {
                                throw new UncheckedIOException(e);
                            }
                            if (isProgress(line)) {
                                out.println("[installer] " + line.strip());
                            }
                        });
            }
        } catch (IOException e) {
            throw new UncheckedIOException("Cannot write " + log, e);
        } catch (ErisException.InstallerFailed e) {
            throw new ErisException.InstallerFailed(
                    e.getMessage() + "\nFull installer output: " + log, e);
        }
    }

    /** The installer prints thousands of lines; the console gets the stages, the log gets all. */
    private static boolean isProgress(String line) {
        return line.startsWith("Considering Minecraft server jar")
                || line.startsWith("Downloading libraries")
                || line.startsWith("Processor:")
                || line.startsWith("The server installed")
                || line.contains("ERROR")
                || line.startsWith("Exception");
    }
}
