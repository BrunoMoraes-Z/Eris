// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bootstrap.core.json.JsonException;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class ReleaseJsonTest {

    @Test
    void releaseRoundTrips() {
        ReleaseManifest release = Fixtures.release();

        assertThat(ReleaseManifestJson.parse(ReleaseManifestJson.write(release)))
                .isEqualTo(release);
    }

    @Test
    void bundledSparkRoundTripsAndStaysOutOfTheFingerprint() {
        ReleaseManifest plain = Fixtures.release();
        ReleaseManifest withSpark = Fixtures.releaseWithSpark();

        assertThat(ReleaseManifestJson.parse(ReleaseManifestJson.write(withSpark)))
                .isEqualTo(withSpark);
        assertThat(withSpark.spark().orElseThrow().coordinate())
                .isEqualTo("me.lucko:spark:1.10.124");
        assertThat(withSpark.spark().orElseThrow().relativePath())
                .isEqualTo("me/lucko/spark/1.10.124/spark-1.10.124.jar");
        assertThat(withSpark.fingerprint()).isEqualTo(plain.fingerprint());
        assertThat(withSpark.components()).isEqualTo(plain.components());
    }

    @Test
    void paperMappingsRoundTripAndStayOutOfThePlan() {
        ReleaseManifest plain = Fixtures.release();
        ReleaseManifest withMappings = Fixtures.releaseWithPaperMappings();

        assertThat(ReleaseManifestJson.parse(ReleaseManifestJson.write(withMappings)))
                .isEqualTo(withMappings);
        assertThat(withMappings.paperMappings().orElseThrow().entry())
                .isEqualTo("META-INF/mappings/reobf.tiny");
        assertThat(withMappings.fingerprint()).isEqualTo(plain.fingerprint());
        assertThat(withMappings.components()).isEqualTo(plain.components());
        assertThat(PreparePlanner.plan(withMappings, PrepareState.fresh()).steps())
                .isEqualTo(PreparePlanner.plan(plain, PrepareState.fresh()).steps());
        assertThat(ReleaseManifestJson.write(plain)).doesNotContain("paperMappings");
    }

    @Test
    void theOptionalLauncherRoundTripsAndStaysOutOfThePlan() {
        ReleaseManifest plain = Fixtures.release();
        ReleaseManifest without = Fixtures.releaseWithPaperMappings();
        ReleaseManifest with = Fixtures.releaseWithPaperMappingsAndLauncher();

        assertThat(without.paperMappings().orElseThrow().launcher()).isEmpty();
        assertThat(ReleaseManifestJson.write(without)).doesNotContain("launcher");
        assertThat(ReleaseManifestJson.parse(ReleaseManifestJson.write(with))).isEqualTo(with);
        assertThat(with.paperMappings().orElseThrow().launcher().orElseThrow().id())
                .isEqualTo("paper-mappings-launcher");
        assertThat(ReleaseManifestJson.write(with)).contains("\"launcher\"");
        assertThat(with.fingerprint()).isEqualTo(plain.fingerprint());
        assertThat(with.components()).isEqualTo(plain.components());
        assertThat(PreparePlanner.plan(with, PrepareState.fresh()).steps())
                .isEqualTo(PreparePlanner.plan(plain, PrepareState.fresh()).steps());
    }

    @Test
    void aPinnedEntryMustStayInsideItsArchive() {
        PinnedComponent archive =
                Fixtures.releaseWithPaperMappings().paperMappings().orElseThrow().archive();

        assertThatThrownBy(() ->
                        new PinnedEntry(
                                archive, "../reobf.tiny", Checksum.sha256(Fixtures.SHA256_C)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new PinnedEntry(archive, "/reobf.tiny", Checksum.sha256(Fixtures.SHA256_C)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void releaseWithBadHashIsRejectedWithAJsonException() {
        String text = ReleaseManifestJson.write(Fixtures.release()).replace("a".repeat(40), "zz");

        assertThatThrownBy(() -> ReleaseManifestJson.parse(text)).isInstanceOf(JsonException.class);
    }

    @Test
    void fingerprintChangesWithAnyPinnedHash() {
        assertThat(Fixtures.release().fingerprint())
                .isNotEqualTo(Fixtures.release("d".repeat(40)).fingerprint());
    }

    @Test
    void lockRoundTrips() {
        Lock lock =
                new Lock(
                        "fp",
                        Instant.parse("2026-12-19T10:15:30Z"),
                        List.of(
                                new Lock.LockedFile(
                                        "libraries/x.jar",
                                        5,
                                        99,
                                        Checksum.sha256(Fixtures.SHA256_C))));

        assertThat(LockJson.parse(LockJson.write(lock))).isEqualTo(lock);
    }

    @Test
    void lockRejectsSha1Entries() {
        assertThatThrownBy(() ->
                        new Lock.LockedFile(
                                "libraries/x.jar", 1, 1, Checksum.sha1(Fixtures.SHA1_A)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
