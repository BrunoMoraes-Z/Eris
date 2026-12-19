// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.papermain;

import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture described by {@code paper-plugin.yml}: proves load and enable ordering against the Hello
 * plugin it declares as a dependency, and that it can see that plugin's classes.
 */
public final class PaperMainPlugin extends JavaPlugin {

    @Override
    public void onLoad() {
        getServer().getConsoleSender().sendMessage("papermain: onLoad");
    }

    @Override
    public void onEnable() {
        boolean sees;
        try {
            Class.forName(
                    "dev.brms.eris.fixture.hello.HelloPlugin", false, getClass().getClassLoader());
            sees = true;
        } catch (ClassNotFoundException e) {
            sees = false;
        }
        getServer().getConsoleSender().sendMessage("papermain: onEnable sees Hello=" + sees);
    }
}
