// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class FtbRanksNodesTest {

    private static LogEntry ftb(String logger, String message) {
        return new LogEntry("INFO", "Worker-Main-11", logger, message, List.of());
    }

    private static final List<String> LISTED =
            List.of(
                    "[08:00:00.000] [Worker-Main-7/DEBUG] [FTB Ranks/]: command.gamerule.doFireTick",
                    "[08:00:00.001] [Worker-Main-7/DEBUG] [FTB Ranks/]: command.eris");
    private static final List<String> COMPLETE =
            List.of(
                    LISTED.get(0),
                    "[08:00:00.002] [Worker-Main-7/DEBUG] [FTB Ranks/]: command.gamerule.playersTfPortalDefaultDelay",
                    "[08:00:00.003] [Worker-Main-7/DEBUG] [FTB Ranks/]: command.gamerule.playersTfPortalDefaultDelay.value");

    @Test
    void theRaceIsEvidencedOnlyByALoggedListThatLacksBothNames() {
        assertThat(FtbRanksNodes.raceEvidence(LISTED)).isTrue();
        assertThat(FtbRanksNodes.raceEvidence(COMPLETE)).isFalse();
        assertThat(FtbRanksNodes.raceEvidence(List.of(COMPLETE.get(0), COMPLETE.get(2))))
                .as("one of the two names present")
                .isFalse();
        assertThat(FtbRanksNodes.raceEvidence(List.of())).as("no debug log").isFalse();
        assertThat(
                        FtbRanksNodes.raceEvidence(
                                List.of(
                                        "[08:00:00.000] [main/DEBUG] [Other/]: command.gamerule.x")))
                .as("FTB Ranks listed nothing")
                .isFalse();
    }

    @Test
    void eachRunIsCorrectedOnItsOwnEvidence() {
        int full = 4935;
        assertThat(FtbRanksNodes.canonical(4939, 4, false)).isEqualTo(full);
        assertThat(FtbRanksNodes.canonical(4937, 4, true)).as("raced, offset").isEqualTo(full);
        assertThat(FtbRanksNodes.canonical(4933, 0, true)).as("raced reference").isEqualTo(full);
        assertThat(FtbRanksNodes.canonical(4935, 0, false)).isEqualTo(full);
    }

    @Test
    void anyOtherShortfallIsNotTolerated() {
        int full = 4935;
        assertThat(FtbRanksNodes.canonical(4933, 0, false))
                .as("two short, no evidence")
                .isNotEqualTo(full);
        assertThat(FtbRanksNodes.canonical(4932, 0, true)).as("three short").isNotEqualTo(full);
        assertThat(FtbRanksNodes.canonical(4934, 0, true)).as("one short").isNotEqualTo(full);
        assertThat(FtbRanksNodes.canonical(4931, 0, true))
                .as("race and two more")
                .isNotEqualTo(full);
        // The /eris offset case: four nodes expected, only two present, and no race in the debug
        // log. The count stays two below and the comparison reports it.
        List<LogEntry> entries = List.of(ftb("FTB Ranks/", "Loaded 4937 command nodes"));
        assertThat(FtbRanksNodes.canonical(entries, 4, false).get(0).message())
                .isEqualTo("Loaded 4933 command nodes");
    }

    @Test
    void onlyFtbRanksCountLinesAreRewritten() {
        List<LogEntry> entries =
                List.of(
                        ftb("FTB Ranks/", "Loaded 4937 command nodes"),
                        ftb("Other/", "Loaded 4937 command nodes"),
                        ftb("FTB Ranks/", "Loading command nodes..."));
        List<LogEntry> out = FtbRanksNodes.canonical(entries, 4, true);
        assertThat(out.get(0).message()).isEqualTo("Loaded 4935 command nodes");
        assertThat(out.get(1)).isEqualTo(entries.get(1));
        assertThat(out.get(2)).isEqualTo(entries.get(2));
        assertThat(FtbRanksNodes.count(entries)).hasValue(4937);
        assertThat(FtbRanksNodes.count(List.of(entries.get(1)))).isEmpty();
    }
}
