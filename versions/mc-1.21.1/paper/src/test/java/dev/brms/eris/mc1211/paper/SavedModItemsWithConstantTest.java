// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Saved mod items once {@code Material} has a constant for them: {@code MOD_WIDGET} ({@code
 * mod:widget}) and {@code MINECRAFT_OLD_THING} ({@code minecraft:old_thing}, a mod entry under
 * {@code minecraft:}) among others.
 */
class SavedModItemsWithConstantTest {

    @Test
    void savedItemsKeepTheirIdentity(@TempDir Path tmp) throws Exception {
        SavedItemsScenario.run(true, tmp.resolve("plugins"));
    }
}
