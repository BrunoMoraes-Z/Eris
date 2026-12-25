// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The thread contract of scoreboards (ADR-058): writes on the server thread, reads anywhere. */
class ScoreboardContractTest {

    private static final Set<String> WRITES =
            Set.of(
                    "display",
                    "createObjective",
                    "createTeam",
                    "resetScores",
                    "resetScore",
                    "unregister",
                    "addEntries",
                    "removeEntries");

    @Test
    void everyWriteIsMainThreadAndEveryReadIsAnyThread() {
        for (Class<?> type :
                Set.of(ScoreboardBridge.class, ObjectiveBridge.class, TeamBridge.class)) {
            for (Method method : type.getDeclaredMethods()) {
                boolean write =
                        method.getName().startsWith("set") || WRITES.contains(method.getName());
                assertThat(method.isAnnotationPresent(MainThread.class))
                        .as(type.getSimpleName() + "#" + method.getName())
                        .isEqualTo(write);
            }
        }
    }

    /** Paper guards the creation; a criterion lookup may register a statistic with the game. */
    @Test
    void onlyTheMainScoreboardAndThePlayersOneAreReadOnAnyThread() {
        for (Method method : Scoreboards.class.getDeclaredMethods()) {
            boolean read = Set.of("main", "shownTo").contains(method.getName());
            assertThat(method.isAnnotationPresent(AnyThread.class))
                    .as(method.getName())
                    .isEqualTo(read);
        }
    }
}
