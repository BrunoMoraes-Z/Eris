// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Saved mod items while {@code Material} has no constant for them, as when a mod is removed. */
class SavedModItemsTest {

    @Test
    void savedItemsKeepTheirIdentity(@TempDir Path tmp) throws Exception {
        SavedItemsScenario.run(false, tmp.resolve("plugins"));
    }
}
