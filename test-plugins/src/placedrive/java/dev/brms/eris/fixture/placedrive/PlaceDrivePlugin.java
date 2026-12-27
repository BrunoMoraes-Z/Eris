// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.placedrive;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Chest;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: what a refused placement leaves in the hand, in the world and on the ground. Every case
 * prints one line, {@code place: <case>: <what was read>}.
 */
public final class PlaceDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final Deque<Runnable> steps = new ArrayDeque<>();

    private World world;
    private boolean refuse;
    private String seen = "no event";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("place: " + text);
    }

    private Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    @EventHandler
    public void onPlace(BlockPlaceEvent event) {
        seen = "event " + text(event.getItemInHand());
        event.setCancelled(refuse);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player bot = event.getPlayer();
        if (!bot.getName().equals(BOT)) {
            return;
        }
        bot.sendMessage("wg: welcome");
        world = bot.getWorld();
        script();
        Bukkit.getScheduler().runTaskTimer(this, this::step, 20, 20);
    }

    private void step() {
        Runnable next = steps.poll();
        if (next != null) {
            next.run();
        }
    }

    private void script() {
        steps.add(() -> {
            bot().setGameMode(GameMode.CREATIVE);
            for (int x = 196; x <= 206; x++) {
                for (int z = 196; z <= 206; z++) {
                    world.getBlockAt(x, Y, z).setType(Material.STONE);
                }
            }
            bot().teleport(new Location(world, 200.5, Y + 1, 200.5));
        });
        steps.add(() -> bot().setGameMode(GameMode.SURVIVAL));
        steps.add(() -> bot().sendMessage("wg: walk 199.5 200.5 walked"));
        steps.add(() -> bot().sendMessage("wg: walk 200.5 200.5 walked"));

        use("roots/refused", Material.ROOTED_DIRT, "iron_hoe", true);
        use("roots/accepted", Material.ROOTED_DIRT, "iron_hoe", false);
        use("last-use/refused", Material.DIRT, "iron_hoe[damage=249]", true);
        use("last-use/accepted", Material.DIRT, "iron_hoe[damage=249]", false);
        use("flint/refused", Material.STONE, "flint_and_steel", true);
        use("flint/accepted", Material.STONE, "flint_and_steel", false);
        use("bed/refused", Material.STONE, "red_bed", true);
        use(
                "chest/refused",
                Material.STONE,
                "chest[container=[{slot:0,item:{id:\"minecraft:diamond\",count:5}}]]",
                true);
        // The same stack, placed: what it still carries.
        use("chest/then-accepted", Material.STONE, null, false);
        steps.add(() -> bot().sendMessage("wg: scenario done"));
    }

    private void use(String name, Material ground, String item, boolean cancel) {
        steps.add(() -> {
            world.getBlockAt(202, Y + 1, 201).setType(Material.AIR, false);
            world.getBlockAt(202, Y + 1, 202).setType(Material.AIR, false);
            world.getBlockAt(202, Y, 201).setType(ground, false);
            world.getEntitiesByClass(Item.class).forEach(Item::remove);
            if (item != null) {
                bot().getInventory().clear();
                bot().getInventory().setHeldItemSlot(0);
                Bukkit.dispatchCommand(
                        Bukkit.getConsoleSender(),
                        "item replace entity " + BOT + " weapon.mainhand with " + item);
            }
            refuse = cancel;
            seen = "no event";
        });
        steps.add(() -> bot().sendMessage("wg: use 202 " + Y + " 201 1"));
        // Long enough for thrown items to show and short enough that none is picked up.
        steps.add(() -> report(name));
    }

    private void report(String name) {
        List<String> drops =
                world.getEntitiesByClass(Item.class).stream()
                        .map(e -> text(e.getItemStack()))
                        .sorted()
                        .collect(Collectors.toList());
        say(
                name
                        + ": "
                        + seen
                        + " hand="
                        + text(bot().getInventory().getItemInMainHand())
                        + " ground="
                        + world.getBlockAt(202, Y, 201).getType()
                        + " above="
                        + above()
                        + " dropped="
                        + drops);
    }

    private String above() {
        var block = world.getBlockAt(202, Y + 1, 201);
        if (block.getState() instanceof Chest chest) {
            int count = 0;
            for (ItemStack stack : chest.getBlockInventory().getContents()) {
                if (stack != null) {
                    count += stack.getAmount();
                }
            }
            return "CHEST holding " + count;
        }
        return block.getType().toString();
    }

    private static String text(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) {
            return "empty";
        }
        String damage =
                stack.getItemMeta() instanceof Damageable meta && meta.getDamage() > 0
                        ? " damage=" + meta.getDamage()
                        : "";
        return stack.getType() + "x" + stack.getAmount() + damage;
    }
}
