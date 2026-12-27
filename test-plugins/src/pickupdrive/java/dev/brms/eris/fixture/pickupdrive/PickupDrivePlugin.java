// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.pickupdrive;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.Set;
import java.util.function.Consumer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.player.PlayerAttemptPickupItemEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerPickupArrowEvent;
import org.bukkit.event.player.PlayerPickupItemEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: the three pickup events and {@code PlayerPickupArrowEvent}. Each case drops something
 * under the bot and prints one line, {@code pickup: <case>: <events> | held <counts> ground
 * <counts>}. An event is listed once however often it repeats.
 */
@SuppressWarnings("deprecation") // PlayerPickupItemEvent
public final class PickupDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final Deque<Runnable> steps = new ArrayDeque<>();
    private final Set<String> events = new LinkedHashSet<>();

    private World world;
    private Consumer<PlayerAttemptPickupItemEvent> attempt = e -> {};
    private Consumer<PlayerPickupItemEvent> player = e -> {};
    private Consumer<EntityPickupItemEvent> entity = e -> {};

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("pickup: " + text);
    }

    private Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    private static String type(Item item) {
        return item.getItemStack().getType().name();
    }

    @EventHandler
    public void onAttempt(PlayerAttemptPickupItemEvent event) {
        events.add(
                "attempt:"
                        + type(event.getItem())
                        + " remaining="
                        + event.getRemaining()
                        + " fly="
                        + event.getFlyAtPlayer());
        attempt.accept(event);
    }

    @EventHandler
    public void onPlayerPickup(PlayerPickupItemEvent event) {
        if (event instanceof PlayerPickupArrowEvent arrow) {
            events.add(
                    "arrow:"
                            + type(event.getItem())
                            + " "
                            + arrow.getArrow().getType()
                            + " remaining="
                            + event.getRemaining());
        } else {
            events.add("player:" + type(event.getItem()) + " remaining=" + event.getRemaining());
        }
        player.accept(event);
    }

    @EventHandler
    public void onEntityPickup(EntityPickupItemEvent event) {
        events.add("entity:" + type(event.getItem()) + " remaining=" + event.getRemaining());
        entity.accept(event);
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

    private static void console(String command) {
        Bukkit.dispatchCommand(Bukkit.getConsoleSender(), command);
    }

    private Location feet() {
        return new Location(world, 200.5, Y + 1, 200.5);
    }

    private void script() {
        steps.add(() -> {
            bot().setGameMode(GameMode.CREATIVE);
            for (int x = 196; x <= 204; x++) {
                for (int z = 196; z <= 204; z++) {
                    world.getBlockAt(x, Y, z).setType(Material.STONE);
                }
            }
            bot().teleport(feet());
        });
        steps.add(() -> bot().setGameMode(GameMode.SURVIVAL));
        steps.add(() -> bot().sendMessage("wg: walk 199.5 200.5 walked"));
        steps.add(() -> bot().sendMessage("wg: walk 200.5 200.5 walked"));

        item("allowed", Material.APPLE, 5, 0, () -> {});
        item("delayed", Material.APPLE, 5, 200, () -> {});
        item("full", Material.APPLE, 5, 0, () -> fill(64));
        item("partial", Material.COBBLESTONE, 10, 0, () -> fill(60));
        item("cancel/attempt", Material.APPLE, 5, 0, () -> attempt = e -> e.setCancelled(true));
        item("cancel/player", Material.APPLE, 5, 0, () -> player = e -> e.setCancelled(true));
        item("cancel/entity", Material.APPLE, 5, 0, () -> entity = e -> e.setCancelled(true));
        item(
                "replaced/player",
                Material.APPLE,
                5,
                0,
                () -> player = e -> e.getItem().setItemStack(new ItemStack(Material.DIAMOND, 2)));
        item(
                "replaced/entity",
                Material.APPLE,
                5,
                0,
                () -> entity = e -> e.getItem().setItemStack(new ItemStack(Material.EMERALD, 7)));

        item(
                "edited/meta",
                Material.APPLE,
                5,
                0,
                () ->
                        player =
                                e -> {
                                    ItemStack stack = e.getItem().getItemStack();
                                    var meta = stack.getItemMeta();
                                    meta.setCustomModelData(7);
                                    stack.setItemMeta(meta);
                                });
        item(
                "edited/amount",
                Material.APPLE,
                5,
                0,
                () -> player = e -> e.getItem().getItemStack().setAmount(1));

        arrow("arrow/allowed", () -> {});
        arrow("arrow/amount", () -> player = e -> e.getItem().getItemStack().setAmount(3));
        arrow("arrow/cancel", () -> player = e -> e.setCancelled(true));
        arrow(
                "arrow/replaced",
                () -> player = e -> e.getItem().setItemStack(new ItemStack(Material.DIAMOND, 3)));

        if (Bukkit.getPluginManager().getPlugin("WorldGuard") != null) {
            item(
                    "worldguard/deny",
                    Material.APPLE,
                    5,
                    0,
                    () -> console("rg flag -w world __global__ item-pickup deny"));
            item(
                    "worldguard/allow",
                    Material.APPLE,
                    5,
                    0,
                    () -> console("rg flag -w world __global__ item-pickup allow"));
        }
        steps.add(() -> bot().sendMessage("wg: scenario done"));
    }

    private void fill(int first) {
        var inventory = bot().getInventory();
        for (int slot = 0; slot < 36; slot++) {
            inventory.setItem(slot, new ItemStack(Material.COBBLESTONE, 64));
        }
        inventory.setItemInOffHand(new ItemStack(Material.SHIELD));
        inventory.setItem(0, new ItemStack(Material.COBBLESTONE, first));
    }

    private void reset() {
        attempt = e -> {};
        player = e -> {};
        entity = e -> {};
        console("kill @e[type=minecraft:item]");
        console("kill @e[type=minecraft:arrow]");
        bot().getInventory().clear();
    }

    private void item(String name, Material material, int count, int delay, Runnable setUp) {
        steps.add(() -> {
            reset();
            setUp.run();
        });
        steps.add(() -> {
            events.clear();
            Item item = world.dropItem(feet(), new ItemStack(material, count));
            item.setPickupDelay(delay);
        });
        steps.add(() -> report(name));
    }

    private void arrow(String name, Runnable setUp) {
        steps.add(() -> {
            reset();
            setUp.run();
        });
        steps.add(() -> {
            events.clear();
            console("summon minecraft:arrow 200.5 " + (Y + 1.1) + " 200.5 {pickup:1b}");
        });
        steps.add(() -> report(name));
    }

    private void report(String name) {
        say(name + ": " + events + " | held " + held() + " ground " + ground());
    }

    private String held() {
        var text = new StringBuilder();
        for (Material material :
                new Material[] {
                    Material.APPLE,
                    Material.COBBLESTONE,
                    Material.DIAMOND,
                    Material.EMERALD,
                    Material.ARROW
                }) {
            int count = 0;
            for (ItemStack stack : bot().getInventory().getContents()) {
                if (stack != null && stack.getType() == material) {
                    count += stack.getAmount();
                    if (stack.hasItemMeta() && stack.getItemMeta().hasCustomModelData()) {
                        text.append("model=")
                                .append(stack.getItemMeta().getCustomModelData())
                                .append(' ');
                    }
                }
            }
            if (count > 0) {
                text.append(material).append('=').append(count).append(' ');
            }
        }
        return text.toString().trim();
    }

    private String ground() {
        var text = new StringBuilder();
        for (Item item : world.getEntitiesByClass(Item.class)) {
            text.append(type(item)).append('=').append(item.getItemStack().getAmount()).append(' ');
        }
        return text.toString().trim();
    }
}
