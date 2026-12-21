// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.configprobe;

import java.io.File;
import org.bukkit.Bukkit;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.SpawnCategory;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-032 Amendment A): reads the config views without a null guard, the way LibreLogin,
 * OldCombatMechanics and EliteMobs do, then does their {@code set} and {@code save}. Every result
 * is one console line "configprobe: &lt;id&gt; &lt;value&gt;" so that Paper and Eris can be
 * compared. Saves go to a file inside the plugin's own data folder, never to the server's
 * spigot.yml.
 */
public final class ConfigProbePlugin extends JavaPlugin {

    @Override
    @SuppressWarnings("deprecation")
    public void onEnable() {
        // LibreLogin: disables itself when a proxy flag is true, no null guard.
        YamlConfiguration spigot = Bukkit.spigot().getSpigotConfig();
        YamlConfiguration paper = Bukkit.spigot().getPaperConfig();
        say(
                "C01",
                "bungeecord="
                        + spigot.getBoolean("settings.bungeecord")
                        + " velocitySpigot="
                        + spigot.getBoolean("settings.velocity-support.enabled")
                        + " velocityPaper="
                        + paper.getBoolean("proxies.velocity.enabled"));
        // OldCombatMechanics: unguarded double read.
        say("C02", "regen=" + spigot.getDouble("world-settings.default.hunger.regen-exhaustion"));
        // InteractionVisualizer.
        say(
                "C03",
                "tracking="
                        + spigot.getInt("world-settings.default.entity-tracking-range.players"));
        // EliteMobs: read, raise, save, read again.
        say("C04", "maxHealth=" + spigot.getDouble("settings.attribute.maxHealth.max"));
        spigot.set("settings.attribute.maxHealth.max", 4096.0);
        spigot.set("probe.unmapped", 7);
        boolean saved = true;
        try {
            spigot.save(new File(getDataFolder(), "probe-spigot.yml"));
        } catch (Exception e) {
            saved = false;
        }
        say(
                "C05",
                "saved="
                        + saved
                        + " maxHealth="
                        + spigot.getDouble("settings.attribute.maxHealth.max")
                        + " again="
                        + Bukkit.spigot()
                                .getConfig()
                                .getDouble("settings.attribute.maxHealth.max"));
        say(
                "C06",
                "sharedInstance="
                        + (Bukkit.spigot().getConfig() == Bukkit.spigot().getSpigotConfig()));
        // The bukkit view.
        YamlConfiguration bukkit = Bukkit.spigot().getBukkitConfig();
        say(
                "C07",
                "end="
                        + bukkit.getBoolean("settings.allow-end")
                        + " throttle="
                        + bukkit.getInt("settings.connection-throttle")
                        + " verbose="
                        + bukkit.getString("settings.deprecated-verbose")
                        + " monsters="
                        + bukkit.getInt("spawn-limits.monsters")
                        + " autosave="
                        + bukkit.getInt("ticks-per.autosave"));
        // PaperTweaks and YVanish read the merged Paper object under __________WORLDS__________.
        say(
                "C08",
                "defaults="
                        + paper.contains("__________WORLDS__________.__defaults__.hunger")
                        + " worldSection="
                        + paper.isConfigurationSection(
                                "__________WORLDS__________." + Bukkit.getWorlds().get(0).getName())
                        + " noPermission="
                        + (paper.getString("messages.no-permission") != null));
        // The Server getters that used to throw.
        say(
                "C09",
                "end="
                        + Bukkit.getAllowEnd()
                        + " nether="
                        + Bukkit.getAllowNether()
                        + " throttle="
                        + Bukkit.getConnectionThrottle()
                        + " shutdown="
                        + Bukkit.getShutdownMessage()
                        + " update="
                        + Bukkit.getUpdateFolder()
                        + " warning="
                        + Bukkit.getWarningState()
                        + " idle="
                        + Bukkit.getIdleTimeout());
        say(
                "C10",
                "monster="
                        + Bukkit.getMonsterSpawnLimit()
                        + " animal="
                        + Bukkit.getAnimalSpawnLimit()
                        + " waterAnimal="
                        + Bukkit.getWaterAnimalSpawnLimit()
                        + " ambient="
                        + Bukkit.getAmbientSpawnLimit()
                        + " axolotl="
                        + Bukkit.getSpawnLimit(SpawnCategory.AXOLOTL)
                        + " ticksAnimal="
                        + Bukkit.getTicksPerAnimalSpawns()
                        + " ticksMonster="
                        + Bukkit.getTicksPerMonsterSpawns()
                        + " ticksAxolotl="
                        + Bukkit.getTicksPerSpawns(SpawnCategory.AXOLOTL));
        say("C11", "permissionMessage=" + Bukkit.getPermissionMessage());
        say(
                "C12",
                "aliases="
                        + Bukkit.getCommandAliases().keySet()
                        + " icanhasbukkit="
                        + String.join("|", Bukkit.getCommandAliases().get("icanhasbukkit")));
        // reloadCommandAliases: re-reads the aliases and registers them again.
        boolean reloaded = Bukkit.reloadCommandAliases();
        say(
                "C14",
                "reload="
                        + reloaded
                        + " aliases="
                        + Bukkit.getCommandAliases().keySet()
                        + " vv="
                        + (Bukkit.getCommandMap().getCommand("vv") != null));
        try {
            Bukkit.getSpawnLimit(SpawnCategory.MISC);
            say("C13", "no exception");
        } catch (IllegalArgumentException e) {
            say("C13", e.getMessage());
        }
    }

    private void say(String id, String text) {
        getServer().getConsoleSender().sendMessage("configprobe: " + id + " " + text);
    }
}
