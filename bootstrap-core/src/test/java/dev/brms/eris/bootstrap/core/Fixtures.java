// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import java.net.URI;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Shared test data. */
final class Fixtures {

    static final String SHA1_A = "a".repeat(40);
    static final String SHA1_B = "b".repeat(40);
    static final String SHA256_C = "c".repeat(64);

    private Fixtures() {}

    static ReleaseManifest release() {
        return release(SHA1_B);
    }

    static ReleaseManifest release(String installerSha1) {
        return new ReleaseManifest(
                "1.21.1",
                "21.1.268",
                21,
                new PinnedComponent(
                        "minecraft-server",
                        URI.create("https://example.invalid/server.jar"),
                        100,
                        Checksum.sha1(SHA1_A),
                        "libraries/net/minecraft/server/1.21.1/server-1.21.1.jar"),
                new PinnedComponent(
                        "neoforge-installer",
                        URI.create("https://example.invalid/installer.jar"),
                        50,
                        Checksum.sha1(installerSha1),
                        ".eris/installer/installer.jar"),
                List.of("libraries"));
    }

    static ReleaseManifest releaseWithSpark() {
        ReleaseManifest base = release();
        return new ReleaseManifest(
                base.minecraft(),
                base.neoForge(),
                base.javaMajor(),
                base.serverJar(),
                base.installer(),
                base.trackedRoots(),
                Optional.of(
                        new BundledMod(
                                "spark",
                                "1.10.124",
                                "me.lucko",
                                "spark",
                                URI.create("https://example.invalid/spark.jar"),
                                1234,
                                Checksum.sha256(SHA256_C),
                                "509aa7ac42023a536bc173bbe3ce75ef600c71c1")));
    }

    static ReleaseManifest releaseWithPaperMappings() {
        ReleaseManifest base = release();
        return new ReleaseManifest(
                base.minecraft(),
                base.neoForge(),
                base.javaMajor(),
                base.serverJar(),
                base.installer(),
                base.trackedRoots(),
                Optional.empty(),
                Optional.of(
                        new PinnedEntry(
                                new PinnedComponent(
                                        "paper-mappings-source",
                                        URI.create("https://example.invalid/paper.jar"),
                                        4321,
                                        Checksum.sha256(SHA256_C),
                                        ".eris/mappings/paper.jar"),
                                "META-INF/mappings/reobf.tiny",
                                Checksum.sha256("d".repeat(64)))));
    }

    static ReleaseManifest releaseWithPaperMappingsAndLauncher() {
        ReleaseManifest base = releaseWithPaperMappings();
        PinnedEntry entry = base.paperMappings().orElseThrow();
        return new ReleaseManifest(
                base.minecraft(),
                base.neoForge(),
                base.javaMajor(),
                base.serverJar(),
                base.installer(),
                base.trackedRoots(),
                Optional.empty(),
                Optional.of(
                        new PinnedEntry(
                                entry.archive(),
                                entry.entry(),
                                entry.entryChecksum(),
                                Optional.of(
                                        new PinnedComponent(
                                                "paper-mappings-launcher",
                                                URI.create("https://example.invalid/launcher.jar"),
                                                9876,
                                                Checksum.sha256(SHA256_C),
                                                ".eris/mappings/launcher.jar")))));
    }

    static Lock lockFor(ReleaseManifest release) {
        return new Lock(
                release.fingerprint(),
                Instant.parse("2026-12-19T00:00:00Z"),
                List.of(
                        new Lock.LockedFile(
                                "libraries/a.jar", 10, 1000, Checksum.sha256(SHA256_C))));
    }
}
