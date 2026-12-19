// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PreparePlannerTest {

    private final ReleaseManifest release = Fixtures.release();

    @Test
    void freshInstallDownloadsPlacesInstallsAndLocks() {
        PreparePlan plan = PreparePlanner.plan(release, PrepareState.fresh());

        assertThat(plan.steps())
                .containsExactly(
                        new PrepareStep.Download(release.serverJar()),
                        new PrepareStep.Download(release.installer()),
                        new PrepareStep.Place(release.serverJar()),
                        new PrepareStep.Place(release.installer()),
                        new PrepareStep.RunInstaller(release.installer(), false),
                        new PrepareStep.RecordLock(List.of("libraries")));
    }

    @Test
    void cachedComponentsAreNotDownloadedAgainAndEnableOffline() {
        PrepareState state =
                new PrepareState(
                        Optional.empty(),
                        Set.of(),
                        Set.of(),
                        Set.of("minecraft-server", "neoforge-installer"),
                        true);

        PreparePlan plan = PreparePlanner.plan(release, state);

        assertThat(plan.steps()).noneMatch(step -> step instanceof PrepareStep.Download);
        assertThat(plan.steps()).contains(new PrepareStep.RunInstaller(release.installer(), true));
    }

    @Test
    void validLockMeansNothingToDo() {
        PrepareState state = stateWith(Fixtures.lockFor(release), Set.of(), Set.of());

        assertThat(PreparePlanner.plan(release, state).upToDate()).isTrue();
    }

    @Test
    void missingLockedFileIsRepairedByInstallingAgain() {
        PrepareState state =
                stateWith(Fixtures.lockFor(release), Set.of("libraries/a.jar"), Set.of());

        PreparePlan plan = PreparePlanner.plan(release, state);

        assertThat(plan.steps()).contains(new PrepareStep.RunInstaller(release.installer(), false));
    }

    @Test
    void corruptedLockedFileIsAnErrorWithItsOwnExitCode() {
        PrepareState state =
                stateWith(Fixtures.lockFor(release), Set.of(), Set.of("libraries/a.jar"));

        assertThatThrownBy(() -> PreparePlanner.plan(release, state))
                .isInstanceOf(ErisException.ChecksumMismatch.class)
                .hasMessageContaining("libraries/a.jar")
                .extracting(e -> ((ErisException) e).exitCode())
                .isEqualTo(21);
    }

    @Test
    void lockOfAnotherReleaseTriggersAFullInstallEvenIfFilesLookFine() {
        ReleaseManifest older = Fixtures.release("d".repeat(40));
        PrepareState state = stateWith(Fixtures.lockFor(older), Set.of(), Set.of());

        PreparePlan plan = PreparePlanner.plan(release, state);

        assertThat(plan.upToDate()).isFalse();
        assertThat(plan.steps()).contains(new PrepareStep.Place(release.serverJar()));
    }

    @Test
    void changedReleaseWinsOverCorruptionOfTheOldLock() {
        ReleaseManifest older = Fixtures.release("d".repeat(40));
        PrepareState state =
                stateWith(Fixtures.lockFor(older), Set.of(), Set.of("libraries/a.jar"));

        assertThat(PreparePlanner.plan(release, state).upToDate()).isFalse();
    }

    private static PrepareState stateWith(Lock lock, Set<String> missing, Set<String> modified) {
        return new PrepareState(Optional.of(lock), missing, modified, Set.of(), false);
    }
}
