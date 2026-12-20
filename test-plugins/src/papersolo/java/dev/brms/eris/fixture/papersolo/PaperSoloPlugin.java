// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.papersolo;

import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: a paper-plugin.yml plugin with no declared dependency. It reports whether it can load
 * the Hello plugin's classes (it must not: paper plugins keep strict declared dependencies).
 */
public final class PaperSoloPlugin extends JavaPlugin {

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
        getServer().getConsoleSender().sendMessage("papersolo: sees Hello=" + sees);
    }
}
