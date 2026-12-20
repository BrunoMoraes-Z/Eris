// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.loaderfail;

import org.bukkit.plugin.java.JavaPlugin;

/** Fixture: must never be enabled, its loader fails. */
public final class LoaderFailPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        getServer().getConsoleSender().sendMessage("LoaderFail enable: reached");
    }
}
