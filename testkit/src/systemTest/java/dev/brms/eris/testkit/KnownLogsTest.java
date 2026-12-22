// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

/** The expected records that a run shows only sometimes, against the shape they take. */
class KnownLogsTest {

    @Test
    void theUpdateCheckAgainstAClosedLoaderIsExpectedWithItsCause() {
        List<String> lines =
                List.of(
                        "[01:00:00] [Eris Async Scheduler #1/ERROR] [eris/]: Plugin Essentials threw"
                                + " while handling task; isolated",
                        "java.lang.NoClassDefFoundError: com/earth2me/essentials/updatecheck/UpdateChecker$1",
                        "\tat Essentials/com.earth2me.essentials.Essentials.run(Essentials.java:1)",
                        "Caused by: java.lang.ClassNotFoundException:"
                                + " com.earth2me.essentials.updatecheck.UpdateChecker$1",
                        "\t... 3 more");

        assertThat(QuietLog.unexplained(lines, List.of(KnownLogs.ESSENTIALS_UPDATE_CHECK)))
                .isEmpty();
    }
}
