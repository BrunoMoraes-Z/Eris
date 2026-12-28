// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.miningdrive;

import com.destroystokyo.paper.event.block.BlockDestroyEvent;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture: {@code BlockDestroyEvent} (a sign or torch that loses its support) and {@code
 * BlockDamageEvent} (a client that starts mining). Every case prints one line, {@code mining:
 * <case>: <what was read>}.
 */
public final class MiningDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;
    private static final int X = 202;
    private static final int Z = 201;

    /**
     * The support cases drop items, and the bot is in survival: the column they use is out of its
     * pickup reach, or a random drop velocity decides whether the report still finds the item.
     */
    private static final int DESTROY_X = 205;

    private final Deque<Runnable> steps = new ArrayDeque<>();

    private World world;
    private boolean cancel;
    private Boolean drop;
    private Boolean instaBreak;
    private String destroyed = "no event";
    private String damaged = "no event";

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("mining: " + text);
    }

    private Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    @EventHandler
    public void onDestroy(BlockDestroyEvent event) {
        if (event.getBlock().getY() != Y + 1) {
            return;
        }
        destroyed =
                event.getBlock().getType()
                        + " new="
                        + event.getNewState().getMaterial()
                        + " effect="
                        + event.getEffectBlock().getMaterial()
                        + " drop="
                        + event.willDrop()
                        + " play="
                        + event.playEffect()
                        + " exp="
                        + event.getExpToDrop();
        event.setCancelled(cancel);
        if (drop != null) {
            event.setWillDrop(drop);
        }
    }

    @EventHandler
    public void onDamage(BlockDamageEvent event) {
        damaged =
                event.getBlock().getType()
                        + " face="
                        + event.getBlockFace()
                        + " item="
                        + text(event.getItemInHand())
                        + " insta="
                        + event.getInstaBreak();
        event.setCancelled(cancel);
        if (instaBreak != null) {
            event.setInstaBreak(instaBreak);
        }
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

        destroy("torch/allowed", Material.TORCH, false, false, null);
        destroy("torch/refused", Material.TORCH, false, true, null);
        destroy("torch/no-drop", Material.TORCH, false, false, false);
        destroy("sign/waterlogged", Material.OAK_SIGN, true, false, null);

        dig("stone/allowed", Material.STONE, null, false, null);
        dig("stone/forced", Material.STONE, "stick", false, true);
        dig("obsidian/forced", Material.OBSIDIAN, null, false, true);
        dig("torch/allowed", Material.TORCH, null, false, null);
        dig("torch/refused", Material.TORCH, null, true, null);
        dig("torch/insta-false", Material.TORCH, null, false, false);
        steps.add(() -> bot().setGameMode(GameMode.CREATIVE));
        dig("creative", Material.STONE, null, true, null);
        steps.add(() -> bot().sendMessage("wg: scenario done"));
    }

    private void reset() {
        cancel = false;
        drop = null;
        instaBreak = null;
        for (int x : new int[] {X, DESTROY_X}) {
            world.getBlockAt(x, Y + 1, Z).setType(Material.AIR, false);
            world.getBlockAt(x, Y, Z).setType(Material.STONE, false);
        }
        world.getEntitiesByClass(Item.class).forEach(Item::remove);
    }

    private void destroy(
            String name, Material block, boolean wet, boolean refused, Boolean willDrop) {
        steps.add(() -> {
            reset();
            world.getBlockAt(DESTROY_X, Y + 1, Z).setType(block, false);
            if (wet) {
                var data =
                        (org.bukkit.block.data.Waterlogged)
                                world.getBlockAt(DESTROY_X, Y + 1, Z).getBlockData();
                data.setWaterlogged(true);
                world.getBlockAt(DESTROY_X, Y + 1, Z).setBlockData(data, false);
            }
        });
        steps.add(() -> {
            cancel = refused;
            drop = willDrop;
            destroyed = "no event";
            // The support goes, with physics.
            world.getBlockAt(DESTROY_X, Y, Z).setType(Material.AIR);
        });
        steps.add(() ->
                say(
                        "destroy/"
                                + name
                                + ": "
                                + destroyed
                                + " block="
                                + world.getBlockAt(DESTROY_X, Y + 1, Z).getType()
                                + " dropped="
                                + drops()));
    }

    private void dig(String name, Material block, String item, boolean refused, Boolean insta) {
        steps.add(() -> {
            reset();
            bot().getInventory().clear();
            bot().getInventory().setHeldItemSlot(0);
            if (item != null) {
                Bukkit.dispatchCommand(
                        Bukkit.getConsoleSender(),
                        "item replace entity " + BOT + " weapon.mainhand with " + item);
            }
            world.getBlockAt(X, Y + 1, Z).setType(block, false);
            cancel = refused;
            instaBreak = insta;
            damaged = "no event";
        });
        steps.add(() -> bot().sendMessage("wg: dig " + X + " " + (Y + 1) + " " + Z));
        steps.add(() ->
                say(
                        "damage/"
                                + name
                                + ": "
                                + damaged
                                + " block="
                                + world.getBlockAt(X, Y + 1, Z).getType()));
    }

    private List<String> drops() {
        return world.getEntitiesByClass(Item.class).stream()
                .map(e -> text(e.getItemStack()))
                .sorted()
                .collect(Collectors.toList());
    }

    private static String text(ItemStack stack) {
        if (stack == null || stack.getType() == Material.AIR) {
            return "empty";
        }
        return stack.getType() + "x" + stack.getAmount();
    }
}
