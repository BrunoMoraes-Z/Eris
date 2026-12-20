// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.flaky;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: enables fine, then throws from every join handler, so the failure boundary must disable
 * it. It also reports whether it can see the Hello plugin's classes (it declared no dependency, so
 * it must not).
 */
public final class FlakyPlugin extends JavaPlugin implements Listener {

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        boolean sees;
        try {
            Class.forName(
                    "dev.brms.eris.fixture.hello.HelloPlugin", false, getClass().getClassLoader());
            sees = true;
        } catch (ClassNotFoundException e) {
            sees = false;
        }
        getServer().getConsoleSender().sendMessage("flaky: sees Hello=" + sees);
        boolean seesPaper;
        try {
            Class.forName(
                    "dev.brms.eris.fixture.papersolo.PaperSoloPlugin",
                    false,
                    getClass().getClassLoader());
            seesPaper = true;
        } catch (ClassNotFoundException e) {
            seesPaper = false;
        }
        getServer().getConsoleSender().sendMessage("flaky: sees PaperSolo=" + seesPaper);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        throw new IllegalStateException("flaky fixture always fails");
    }
}
