// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.RejectedExecutionException;
import org.junit.jupiter.api.Test;

/**
 * Compile-level contract of {@link ConfigurationOrderPort}; the scheduler order test lives in
 * plugin-runtime.
 */
class ConfigurationOrderPortTest {

    @Test
    void theOnlyMethodIsCallableFromAnyThread() throws Exception {
        var method =
                ConfigurationOrderPort.class.getMethod("afterPluginInboundHops", Runnable.class);
        assertThat(method.isAnnotationPresent(AnyThread.class)).isTrue();
    }

    @Test
    void aRefusingPortSignalsWithTheUncheckedRejection() {
        ConfigurationOrderPort closed =
                task -> {
                    throw new RejectedExecutionException("closed");
                };
        assertThatThrownBy(() -> closed.afterPluginInboundHops(() -> {}))
                .isInstanceOf(RejectedExecutionException.class);
    }

    @Test
    void aQueueingPortRunsTasksInCallOrder() {
        List<Runnable> queue = new ArrayList<>();
        ConfigurationOrderPort port = queue::add;
        List<String> ran = new ArrayList<>();
        port.afterPluginInboundHops(() -> ran.add("first"));
        port.afterPluginInboundHops(() -> ran.add("second"));
        assertThat(ran).isEmpty();
        queue.forEach(Runnable::run);
        assertThat(ran).containsExactly("first", "second");
    }
}
