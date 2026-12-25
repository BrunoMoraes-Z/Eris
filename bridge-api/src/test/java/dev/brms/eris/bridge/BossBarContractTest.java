// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.util.Set;
import org.junit.jupiter.api.Test;

/** The thread contract of boss bars (ADR-053): writes on the server thread, reads anywhere. */
class BossBarContractTest {

    @Test
    void everyWriteOfABarIsMainThreadAndEveryReadIsAnyThread() {
        for (Method method : BossBarBridge.class.getDeclaredMethods()) {
            boolean write =
                    method.getName().startsWith("set")
                            || Set.of("addViewer", "removeViewer").contains(method.getName());
            assertThat(method.isAnnotationPresent(MainThread.class))
                    .as(method.getName())
                    .isEqualTo(write);
        }
    }

    /** A call that returns a value cannot be queued, so an unkeyed bar is made on any thread. */
    @Test
    void anUnkeyedBarIsMadeOnAnyThreadAndTheGamesListIsWrittenOnTheMainThread() {
        for (Method method : BossBars.class.getDeclaredMethods()) {
            boolean write = Set.of("createKeyed", "removeKeyed").contains(method.getName());
            assertThat(method.isAnnotationPresent(MainThread.class))
                    .as(method.getName())
                    .isEqualTo(write);
        }
    }
}
