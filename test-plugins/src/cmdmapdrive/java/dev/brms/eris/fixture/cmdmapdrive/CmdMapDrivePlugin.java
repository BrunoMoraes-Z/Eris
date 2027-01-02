// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.cmdmapdrive;

import java.lang.reflect.Field;
import java.util.List;
import java.util.Map;
import org.bukkit.command.Command;
import org.bukkit.command.CommandMap;
import org.bukkit.command.CommandSender;
import org.bukkit.command.SimpleCommandMap;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * The idiom plugins use to register a command without declaring it: read the {@code commandMap}
 * field off {@code getServer().getClass()}. It names no server internals, so no NMS grant applies
 * to it (ADR-036).
 */
public final class CmdMapDrivePlugin extends JavaPlugin {

    @Override
    public void onEnable() {
        try {
            Field field = getServer().getClass().getDeclaredField("commandMap");
            field.setAccessible(true);
            CommandMap map = (CommandMap) field.get(getServer());
            map.register("cmdmapdrive", command());
            Field known = SimpleCommandMap.class.getDeclaredField("knownCommands");
            Field inherited = map.getClass().getSuperclass().getDeclaredField("knownCommands");
            known.setAccessible(true);
            inherited.setAccessible(true);
            getLogger()
                    .info(
                            "cmdmap server="
                                    + getServer().getClass().getSimpleName()
                                    + " same="
                                    + (map == getServer().getCommandMap())
                                    + " known="
                                    + ((Map<?, ?>) known.get(map)).containsKey("cmdmapfield")
                                    + " inherited="
                                    + ((Map<?, ?>) inherited.get(map)).containsKey("cmdmapfield"));
        } catch (ReflectiveOperationException e) {
            getLogger().severe("cmdmap failed " + e);
        }
    }

    private static Command command() {
        return new Command("cmdmapfield") {
            @Override
            public boolean execute(CommandSender sender, String label, String[] args) {
                sender.sendMessage("cmdmap-ran " + String.join(",", args));
                return true;
            }

            @Override
            public List<String> tabComplete(CommandSender sender, String alias, String[] args) {
                return List.of("alpha", "beta");
            }
        };
    }
}
