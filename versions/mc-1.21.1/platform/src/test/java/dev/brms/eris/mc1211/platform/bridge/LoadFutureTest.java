// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

@Timeout(30)
class LoadFutureTest {

    private static final String STOPPING =
            "Asynchronous block read aborted: the server is stopping";

    /** Longer than several wait slices, so that the waiter looks at the server while it waits. */
    private static final long SLOW_MILLIS = 800;

    private final AtomicBoolean ended = new AtomicBoolean();
    private final LoadFuture<Optional<String>> load = new LoadFuture<>(ended::get);

    @Test
    void stagesBehindACompletedLoadAreWaitedForAfterTheServerEnded() throws Exception {
        load.complete(Optional.of("chunk"));
        ended.set(true);

        CompletableFuture<String> applied = load.thenApplyAsync(chunk -> slowly(chunk.get()));
        CompletableFuture<String> composed =
                load.thenCompose(chunk -> CompletableFuture.supplyAsync(() -> slowly("saved")));
        CompletableFuture<String> timed = load.thenApplyAsync(chunk -> slowly("timed"));

        assertThat(applied.join()).isEqualTo("chunk");
        assertThat(composed.join()).isEqualTo("saved");
        assertThat(timed.get(20, TimeUnit.SECONDS)).isEqualTo("timed");
    }

    @Test
    void aPendingLoadReleasesItsWaitersWhenTheServerEnds() {
        CompletableFuture<Boolean> derived = load.thenApply(Optional::isPresent);
        ended.set(true);

        assertThatThrownBy(load::join)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(STOPPING);
        assertThatThrownBy(() -> derived.get(20, TimeUnit.SECONDS))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(STOPPING);
        assertThat(load).isNotDone();
    }

    @Test
    void anAbandonedLoadThrowsToWaitersAndIsEmptyToCallbacks() {
        CompletableFuture<Boolean> derived = load.thenApply(Optional::isPresent);
        load.abandon(Optional.empty());

        assertThat(derived.getNow(true)).isFalse();
        assertThatThrownBy(derived::join)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(STOPPING);
        assertThatThrownBy(derived::get)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(STOPPING);
    }

    @Test
    void aStageTheCallerCompletedBeforeTheAbandonKeepsItsValue() {
        CompletableFuture<String> completed = load.thenApply(chunk -> "loaded");
        completed.complete("given up");
        CompletableFuture<String> timedOut =
                load.thenApply(chunk -> "loaded")
                        .completeOnTimeout("late", 1, TimeUnit.MILLISECONDS);
        assertThat(timedOut.join()).isEqualTo("late");

        load.abandon(Optional.empty());

        assertThat(completed.join()).isEqualTo("given up");
        assertThat(timedOut.join()).isEqualTo("late");
    }

    private static String slowly(String value) {
        try {
            Thread.sleep(SLOW_MILLIS);
        } catch (InterruptedException e) {
            throw new IllegalStateException(e);
        }
        return value;
    }
}
