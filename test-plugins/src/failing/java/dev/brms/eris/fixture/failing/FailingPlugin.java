// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.failing;

import org.bukkit.plugin.java.JavaPlugin;

/** Fixture: throws in {@code onEnable}; the server must disable it and carry on. */
public final class FailingPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        getServer().getConsoleSender().sendMessage("failing: enabling");
        if (Boolean.getBoolean("eris.fixture.failing.ticket")) {
            getServer().getWorlds().get(0).addPluginChunkTicket(5, 5, this);
        }
        if (!Boolean.getBoolean("eris.fixture.failing.enable.succeeds")) {
            throw new IllegalStateException("failing fixture refuses to enable");
        }
    }

    @Override
    public void onDisable() {
        getServer().getConsoleSender().sendMessage("failing: disabled");
        if (Boolean.getBoolean("eris.fixture.failing.disable")) {
            throw new IllegalStateException("failing fixture refuses to disable");
        }
    }
}
