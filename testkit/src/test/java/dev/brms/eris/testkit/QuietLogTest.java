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
                        "[01:00:00] [Server thread/FATAL] [eris/]: Preparing crash report",
                        "[01:00:00 FATAL]: Error executing task",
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

    @Test
    void aFailedPublicKeyFetchIsNotAProblemButTheNextRecordStillIs() {
        String next = "[01:00:01] [Server thread/ERROR] [eris/]: Plugin threw";
        List<String> lines =
                List.of(
                        "[01:00:00] [Yggdrasil Key Fetcher/ERROR]"
                                + " [mojang/YggdrasilServicesKeyInfo]: Failed to request yggdrasil"
                                + " public key",
                        "com.mojang.authlib.exceptions.MinecraftClientException: Failed to read",
                        "\tat a.B.run(B.java:1)",
                        "Caused by: java.net.UnknownHostException: api.minecraftservices.com",
                        next);

        assertThat(QuietLog.problems(lines)).containsExactly(next);
    }

    private static final List<String> KNOWN =
            List.of(
                    "[01:00:00] [Server thread/INFO] [x/]: fine",
                    "[01:00:01] [Server thread/ERROR] [eris/]: Plugin P threw while handling event E",
                    "java.lang.UnsupportedOperationException: Chunk#getChunkSnapshot",
                    "\tat a.B.run(B.java:1)",
                    "Caused by: java.lang.IllegalStateException: why",
                    "\t... 3 more",
                    "[01:00:02] [Server thread/ERROR] [eris/]: [P] not supported");

    private static final List<QuietLog.Expected> EXPECTED =
            List.of(
                    QuietLog.Expected.thrown("the gap", 1, 1, "Plugin P threw", "getChunkSnapshot")
                            .causedBy("IllegalStateException: why"),
                    QuietLog.Expected.line("the notice", 1, "\\[P] not supported"));

    @Test
    void expectedRecordsAreConsumedWhole() {
        assertThat(QuietLog.unexplained(KNOWN, EXPECTED)).isEmpty();
    }

    @Test
    void aNewProblemIsUnexplainedEvenUnderAnExpectedRecord() {
        List<String> lines = new java.util.ArrayList<>(KNOWN);
        lines.add(6, "java.lang.NullPointerException: printed, not logged");
        lines.add(7, "\tat a.C.run(C.java:2)");

        assertThat(QuietLog.unexplained(lines, EXPECTED))
                .containsExactly(
                        "java.lang.NullPointerException: printed, not logged\n"
                                + "\tat a.C.run(C.java:2)");
    }

    @Test
    void anUndeclaredCauseOrSuppressedThrowableUnderAnExpectedRecordIsUnexplained() {
        for (String nested :
                List.of(
                        "Caused by: java.lang.NoClassDefFoundError: a/B",
                        "\tSuppressed: java.io.IOException: disk full",
                        "\t\tCaused by: java.lang.NullPointerException")) {
            List<String> lines = new java.util.ArrayList<>(KNOWN);
            lines.add(5, nested);

            assertThat(QuietLog.unexplained(lines, EXPECTED))
                    .as(nested)
                    .hasSize(2)
                    .first()
                    .asString()
                    .contains(nested);
        }
    }

    @Test
    void anotherThrowableUnderTheSameHeaderIsUnexplained() {
        List<String> lines = new java.util.ArrayList<>(KNOWN);
        lines.set(2, "java.lang.NullPointerException");

        assertThat(QuietLog.unexplained(lines, EXPECTED))
                .hasSize(2)
                .last()
                .asString()
                .isEqualTo("expected 1..1 of 'the gap', saw 0");
    }

    @Test
    void aCountOutsideItsBoundsIsUnexplained() {
        List<String> lines = new java.util.ArrayList<>(KNOWN);
        lines.addAll(KNOWN);

        assertThat(QuietLog.unexplained(lines, EXPECTED))
                .containsExactly(
                        "expected 1..1 of 'the gap', saw 2",
                        "expected 1..1 of 'the notice', saw 2");
    }

    @Test
    void aThrowableWhoseNameGoesOnAfterExceptionStartsItsOwnRecord() {
        List<String> lines =
                List.of(
                        "[01:00:00] [a/WARN] [x/]: lookup failed",
                        "a.b.DataRequestExceptionShared: disabled",
                        "\tat a.B.run(B.java:1)");

        assertThat(
                        QuietLog.unexplained(
                                lines,
                                List.of(
                                        QuietLog.Expected.thrown(
                                                "offline", 1, 1, "lookup failed", "disabled$"))))
                .isEmpty();
    }

    @Test
    void anUncaughtExceptionAfterAnExpectedTraceIsUnexplained() {
        List<String> lines = new java.util.ArrayList<>(KNOWN);
        lines.add(6, "Exception in thread \"worker\" java.lang.NullPointerException");
        lines.add(7, "\tat a.C.run(C.java:2)");

        assertThat(QuietLog.unexplained(lines, EXPECTED))
                .containsExactly(
                        "Exception in thread \"worker\" java.lang.NullPointerException\n"
                                + "\tat a.C.run(C.java:2)");
    }
}
