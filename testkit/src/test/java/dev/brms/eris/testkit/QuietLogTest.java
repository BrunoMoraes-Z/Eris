// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class QuietLogTest {

    @Test
    void errorLinesUnsupportedOperationsAndBareStackTracesAreProblems() {
        List<String> bad =
                List.of(
                        "[01:00:00] [Server thread/ERROR] [eris/]: Plugin threw",
                        "[01:00:00 ERROR]: Could not pass event",
                        "[01:00:00] [Server thread/WARN] [eris/]: java.lang"
                                + ".UnsupportedOperationException: Player#locale()",
                        "java.lang.UnsupportedOperationException: nope",
                        "\tat eris-plugin-layer/dev.brms.eris.Unsupported.method(Unsupported.java:12)",
                        "\tat TRANSFORMER/eris@0.1.0-SNAPSHOT/a.B.run(B.java:1) ~[x.jar%23119!/:?] {}",
                        "    at me.lucko.Thing$$Lambda/0x1.run(Unknown Source)");
        assertThat(QuietLog.problems(bad)).containsExactlyElementsOf(bad);
    }

    @Test
    void ordinaryLinesAreNot() {
        assertThat(
                        QuietLog.problems(
                                List.of(
                                        "[01:00:00 WARN]: SERVER IS RUNNING IN OFFLINE MODE!",
                                        "[01:00:00] [main/INFO] [x/]: look at (this)",
                                        "ErisBot[/127.0.0.1:1] logged in at (1.0, 2.0, 3.0)",
                                        "  at the moment (nothing)")))
                .isEmpty();
    }
}
