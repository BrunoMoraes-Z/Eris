// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.dispatchdrive;

import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.BlockCommandSender;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture for ADR-034: when the bot joins it runs {@code tp}, {@code give} and an unknown label
 * through {@code Bukkit#dispatchCommand} as the console, reports the three results, then reports
 * what the commands did to the player a few ticks later. Paper build 133 and Eris must print the
 * same lines.
 */
public final class DispatchDrivePlugin extends JavaPlugin implements Listener, CommandExecutor {

    private boolean commandBlockReported;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        getCommand("dispatchdrive").setExecutor(this);
        say("enabled");
    }

    /**
     * {@code /dispatchdrive hello <args>} is the target of the alias; {@code /dispatchdrive cb} is
     * run by the command block and reports the sender it received (ADR-034 Amendment B).
     */
    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args.length > 0 && args[0].equals("hello")) {
            say("alias handler args=" + String.join(",", args));
            return true;
        }
        if (args.length > 0 && args[0].equals("cb") && !commandBlockReported) {
            commandBlockReported = true;
            if (sender instanceof BlockCommandSender block) {
                var at = block.getBlock();
                say(
                        "cb=BlockCommandSender name="
                                + block.getName()
                                + " "
                                + at.getX()
                                + " "
                                + at.getY()
                                + " "
                                + at.getZ());
            } else {
                say("cb=other");
            }
        }
        return true;
    }

    /**
     * Aliases from commands.yml (Paper) or [commands.aliases] (Eris), then a zombie, then a block.
     */
    private void aliasPhase(Player bot) {
        var console = Bukkit.getConsoleSender();
        boolean plugin = Bukkit.dispatchCommand(console, "ddhello first second");
        boolean vanilla = Bukkit.dispatchCommand(console, "ddtp " + bot.getName());
        say("alias=" + (plugin ? "ran" : "failed") + "/" + (vanilla ? "ran" : "failed"));
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            var at = bot.getLocation();
                            say("alias effect x=" + at.getBlockX() + " z=" + at.getBlockZ());
                            entityPhase(bot);
                        },
                        2L);
    }

    /** A non-player entity runs commands: it never ran one before, so the sender is built fresh. */
    private void entityPhase(Player bot) {
        Entity zombie =
                bot.getWorld()
                        .spawnEntity(new Location(bot.getWorld(), 70, 90, 70), EntityType.ZOMBIE);
        if (zombie instanceof LivingEntity living) {
            living.setAI(false);
        }
        // The entity's command source has permission level 0, so on Paper both commands are
        // refused by the vanilla permission check while dispatchCommand still answers true: the
        // zombie stays put and nothing is broadcast. The row compares exactly that.
        String entity;
        try {
            boolean saidHi = Bukkit.dispatchCommand((CommandSender) zombie, "say hi");
            boolean tp = Bukkit.dispatchCommand((CommandSender) zombie, "tp @s 80 90 80");
            entity = String.valueOf(saidHi && tp);
        } catch (RuntimeException e) {
            entity = e.getClass().getSimpleName();
        }
        say("entity=" + entity);
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            var at = zombie.getLocation();
                            say("entity effect x=" + at.getBlockX() + " z=" + at.getBlockZ());
                            zombie.remove();
                            // Let the chunks around the bot's new position start ticking, or a
                            // scheduled block tick (the command block) can be skipped.
                            Bukkit.getScheduler().runTaskLater(this, () -> blockPhase(bot), 60L);
                        },
                        2L);
    }

    /**
     * A command block next to the bot runs {@code /dispatchdrive cb} when a redstone block beside
     * it powers it (an {@code auto:1b} block placed by {@code setblock} is never ticked).
     */
    private void blockPhase(Player bot) {
        var console = Bukkit.getConsoleSender();
        int x = bot.getLocation().getBlockX() + 3;
        int y = bot.getLocation().getBlockY();
        int z = bot.getLocation().getBlockZ();
        Bukkit.dispatchCommand(console, "forceload add " + x + " " + z);
        boolean placed =
                Bukkit.dispatchCommand(
                        console,
                        "setblock "
                                + x
                                + " "
                                + y
                                + " "
                                + z
                                + " minecraft:command_block{Command:\"dispatchdrive cb\"}");
        boolean powered =
                Bukkit.dispatchCommand(
                        console,
                        "setblock " + x + " " + y + " " + (z + 1) + " minecraft:redstone_block");
        placed = placed && powered;
        say("cb placed=" + placed);
        // Pulse the redstone block again every second: the block tick of a chunk that has not
        // reached ticking status yet is skipped, and the handler reports only the first run.
        for (int pulse = 1; pulse <= 4; pulse++) {
            Bukkit.getScheduler()
                    .runTaskLater(
                            this,
                            () -> {
                                String at = x + " " + y + " " + (z + 1);
                                Bukkit.dispatchCommand(
                                        console, "setblock " + at + " minecraft:air");
                                Bukkit.dispatchCommand(
                                        console, "setblock " + at + " minecraft:redstone_block");
                            },
                            20L * pulse);
        }
        Bukkit.getScheduler().runTaskLater(this, () -> bot.sendMessage("dispatch: done"), 100L);
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("dispatch: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player bot = event.getPlayer();
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            var console = Bukkit.getConsoleSender();
                            boolean tp =
                                    Bukkit.dispatchCommand(
                                            console, "tp " + bot.getName() + " 100 90 100");
                            boolean give =
                                    Bukkit.dispatchCommand(
                                            console,
                                            "give " + bot.getName() + " minecraft:diamond 3");
                            boolean unknown =
                                    Bukkit.dispatchCommand(console, "erisnosuchcommand 1 2");
                            // Paper's own handling of the line: case, repeated spaces, no slash.
                            boolean spaced =
                                    Bukkit.dispatchCommand(
                                            console,
                                            "  GIVE   "
                                                    + bot.getName()
                                                    + "  minecraft:diamond   1");
                            boolean slash =
                                    Bukkit.dispatchCommand(
                                            console,
                                            "/give " + bot.getName() + " minecraft:diamond 1");
                            String empty;
                            try {
                                empty = String.valueOf(Bukkit.dispatchCommand(console, ""));
                            } catch (RuntimeException e) {
                                empty = e.getClass().getSimpleName();
                            }
                            say("ran=" + tp + "/" + give + "/" + unknown);
                            say("shape spaced=" + spaced + " slash=" + slash + " empty=" + empty);
                            Bukkit.getScheduler()
                                    .runTaskLater(
                                            this,
                                            () -> {
                                                int diamonds = 0;
                                                for (var stack : bot.getInventory().getContents()) {
                                                    if (stack != null
                                                            && stack.getType()
                                                                    == Material.DIAMOND) {
                                                        diamonds += stack.getAmount();
                                                    }
                                                }
                                                var at = bot.getLocation();
                                                say(
                                                        "effect x="
                                                                + at.getBlockX()
                                                                + " z="
                                                                + at.getBlockZ()
                                                                + " diamonds="
                                                                + diamonds);
                                                aliasPhase(bot);
                                            },
                                            2L);
                        },
                        40L);
    }
}
