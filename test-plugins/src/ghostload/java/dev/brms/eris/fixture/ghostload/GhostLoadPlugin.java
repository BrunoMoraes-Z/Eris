// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.ghostload;

import org.bukkit.plugin.java.JavaPlugin;

/** Fixture: declares a command and throws in {@code onLoad}. */
public final class GhostLoadPlugin extends JavaPlugin {

    @Override
    public void onLoad() {
        throw new IllegalStateException("ghostload refuses to load");
    }
}
