// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class FtbRanksNodesTest {

    private static LogEntry ftb(String logger, String message) {
        return new LogEntry("INFO", "Worker-Main-11", logger, message, List.of());
    }

    @Test
    void theOffsetIsRemovedAndExactlyTheRaceShortfallIsTolerated() {
        assertThat(FtbRanksNodes.canonical(4939, 4, 4935)).isEqualTo(4935);
        assertThat(FtbRanksNodes.canonical(4937, 4, 4935)).as("two nodes short").isEqualTo(4935);
        assertThat(FtbRanksNodes.canonical(4936, 4, 4935)).as("one short").isEqualTo(4932);
        assertThat(FtbRanksNodes.canonical(4935, 4, 4935)).as("three short").isEqualTo(4931);
        assertThat(FtbRanksNodes.canonical(4941, 4, 4935)).as("two extra").isEqualTo(4937);
        assertThat(FtbRanksNodes.canonical(4935, 0, 4935)).isEqualTo(4935);
    }

    @Test
    void onlyFtbRanksCountLinesAreRewritten() {
        List<LogEntry> entries =
                List.of(
                        ftb("FTB Ranks/", "Loaded 4937 command nodes"),
                        ftb("Other/", "Loaded 4937 command nodes"),
                        ftb("FTB Ranks/", "Loading command nodes..."));
        List<LogEntry> out = FtbRanksNodes.canonical(entries, 4, 4935);
        assertThat(out.get(0).message()).isEqualTo("Loaded 4935 command nodes");
        assertThat(out.get(1)).isEqualTo(entries.get(1));
        assertThat(out.get(2)).isEqualTo(entries.get(2));
        assertThat(FtbRanksNodes.count(entries)).hasValue(4937);
        assertThat(FtbRanksNodes.count(List.of(entries.get(1)))).isEmpty();
    }
}
