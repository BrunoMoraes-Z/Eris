// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.essdrive;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Sign;
import org.bukkit.block.sign.Side;
import org.bukkit.command.Command;
import org.bukkit.command.CommandExecutor;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/**
 * The {@code /essprobe} command of the two player scenarios: it prepares the scene (a stone
 * platform, positions, inventories) and reports, as chat to the one who typed it, what the
 * EssentialsX command under test left behind.
 */
@SuppressWarnings("deprecation") // the legacy text getters are what EssentialsX writes
final class EssProbe implements CommandExecutor {

    private static final int FLOOR = 100;

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            run(sender, args);
        } catch (RuntimeException e) {
            sender.sendMessage(
                    "probe threw " + e.getClass().getSimpleName() + " " + e.getMessage());
        }
        return true;
    }

    private static void run(CommandSender sender, String[] args) {
        World world = Bukkit.getWorlds().get(0);
        switch (args[0]) {
            case "base" -> {
                for (int x = -24; x <= 24; x++) {
                    for (int z = -24; z <= 24; z++) {
                        world.getBlockAt(x, FLOOR, z).setType(Material.STONE);
                        for (int y = FLOOR + 1; y <= FLOOR + 4; y++) {
                            world.getBlockAt(x, y, z).setType(Material.AIR);
                        }
                    }
                }
                sender.sendMessage("probe base done");
            }
            case "at" -> {
                Player player = Bukkit.getPlayerExact(args[1]);
                player.teleport(
                        new Location(
                                world,
                                Integer.parseInt(args[2]) + 0.5,
                                FLOOR + 1,
                                Integer.parseInt(args[3]) + 0.5,
                                0f,
                                0f));
                sender.sendMessage("probe at done " + args[1]);
            }
            case "give" -> {
                Player player = Bukkit.getPlayerExact(args[1]);
                int amount = Integer.parseInt(args[4]);
                player.getInventory()
                        .setItem(
                                Integer.parseInt(args[2]),
                                amount == 0
                                        ? null
                                        : new ItemStack(Material.matchMaterial(args[3]), amount));
                sender.sendMessage("probe give done " + args[1]);
            }
            case "clear" -> {
                Bukkit.getPlayerExact(args[1]).getInventory().clear();
                sender.sendMessage("probe clear done " + args[1]);
            }
            case "hp" -> {
                Player player = Bukkit.getPlayerExact(args[1]);
                player.setHealth(Double.parseDouble(args[2]));
                sender.sendMessage("probe hp done " + args[1]);
            }
            case "state" -> sender.sendMessage(state(Bukkit.getPlayerExact(args[1])));
            case "block" -> {
                var block =
                        world.getBlockAt(
                                Integer.parseInt(args[1]),
                                Integer.parseInt(args[2]),
                                Integer.parseInt(args[3]));
                String text = "probe block " + block.getType();
                if (block.getState() instanceof Sign sign) {
                    String lines = String.join("|", sign.getSide(Side.FRONT).getLines());
                    text += " lines=" + lines.replace('\u00a7', '&');
                }
                sender.sendMessage(text);
            }
            default -> sender.sendMessage("probe unknown " + args[0]);
        }
    }

    private static String state(Player player) {
        Location where = player.getLocation();
        List<String> items = new ArrayList<>();
        ItemStack[] contents = player.getInventory().getContents();
        for (int slot = 0; slot < contents.length; slot++) {
            ItemStack stack = contents[slot];
            if (stack != null && !stack.getType().isAir()) {
                String named =
                        stack.hasItemMeta() && stack.getItemMeta().hasDisplayName()
                                ? "(" + stack.getItemMeta().getDisplayName() + ")"
                                : "";
                items.add(slot + ":" + stack.getType() + "x" + stack.getAmount() + named);
            }
        }
        return "probe state "
                + player.getName()
                + " at="
                + where.getBlockX()
                + ","
                + where.getBlockY()
                + ","
                + where.getBlockZ()
                + " disp="
                + player.getDisplayName().replace('\u00a7', '&')
                + " list="
                + player.getPlayerListName().replace('\u00a7', '&')
                + " hp="
                + player.getHealth()
                + " items="
                + items;
    }
}
