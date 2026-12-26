// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.labeltaker;

import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: a {@code plugin.yml} command named {@code version}, which the built-in keeps, and a
 * command registered at run time as {@code pl}, an alias of {@code /plugins} that it takes, as on
 * Paper.
 */
public final class LabelTakerPlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        getServer()
                .getCommandMap()
                .register(
                        "labeltaker",
                        new Command("pl") {
                            @Override
                            public boolean execute(
                                    CommandSender sender, String label, String[] args) {
                                sender.sendMessage("labeltaker pl");
                                return true;
                            }
                        });
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        sender.sendMessage("labeltaker " + command.getName() + " as " + label);
        return true;
    }
}
