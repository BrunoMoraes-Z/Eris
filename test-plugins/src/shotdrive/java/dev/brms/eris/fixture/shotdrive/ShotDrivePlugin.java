// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.shotdrive;

import com.destroystokyo.paper.event.player.PlayerElytraBoostEvent;
import com.destroystokyo.paper.event.player.PlayerLaunchProjectileEvent;
import com.destroystokyo.paper.event.player.PlayerReadyArrowEvent;
import io.papermc.paper.event.entity.EntityLoadCrossbowEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;
import java.util.function.BooleanSupplier;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.entity.Projectile;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.ArrowBodyCountChangeEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track I3): when {@code ErisBot} joins, it throws, places, loads and shoots with
 * real client packets; the plugin answers the events and records what the inventory ends with.
 */
public final class ShotDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    /** Longer than the longest cooldown a throw leaves (a pearl's 20 ticks). */
    private static final int COOLDOWN = 25;

    /** Ticks after the client is done, for what its action started to be over. */
    private static final int SETTLE = 5;

    /** A step runs once {@code ready} holds, or after {@code ticks} ticks without it. */
    private record Step(int ticks, BooleanSupplier ready, Runnable run) {}

    private static final int TIMEOUT = 200;

    private final Deque<Step> steps = new ArrayDeque<>();
    private final List<String> seen = new ArrayList<>();

    private String answer = "";
    private int launched;
    private boolean walked;
    private boolean done;
    private int ticks;
    private int waited;
    private final Map<Material, Integer> thrownAt = new HashMap<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (command.getName().equals("shotdone")) {
            done = true;
        } else {
            walked = true;
        }
        return true;
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("shot: " + text);
    }

    @EventHandler
    public void on(PlayerLaunchProjectileEvent event) {
        thrownAt.put(event.getItemStack().getType(), ticks);
        seen.add(
                "launch "
                        + event.getProjectile().getType()
                        + " "
                        + event.getItemStack().getType()
                        + " "
                        + event.getItemStack().getAmount()
                        + " consume="
                        + event.shouldConsume());
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        } else if (answer.equals("keep")) {
            event.setShouldConsume(false);
        }
    }

    @EventHandler
    public void on(PlayerElytraBoostEvent event) {
        seen.add("boost " + event.getItemStack().getType() + " " + event.getHand());
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        } else if (answer.equals("keep")) {
            event.setShouldConsume(false);
        }
    }

    @EventHandler
    public void on(ProjectileLaunchEvent event) {
        seen.add("spawn " + event.getEntity().getType());
        launched++;
        if (answer.equals("spawn")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerReadyArrowEvent event) {
        String row = "ready " + event.getBow().getType() + " " + event.getArrow().getType();
        // Looked up more than once by both servers, by different counts of calls.
        if (!seen.contains(row)) {
            seen.add(row);
        }
        if (answer.equals("cancel-all")
                || answer.equals("cancel-plain") && event.getArrow().getType() == Material.ARROW) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(EntityLoadCrossbowEvent event) {
        seen.add(
                "load "
                        + event.getCrossbow().getType()
                        + " "
                        + event.getHand()
                        + " consume="
                        + event.shouldConsumeItem());
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        } else if (answer.equals("keep")) {
            event.setConsumeItem(false);
        }
    }

    @EventHandler
    public void on(ArrowBodyCountChangeEvent event) {
        if (!(event.getEntity() instanceof Player)) {
            return;
        }
        seen.add(
                "arrows "
                        + event.getOldAmount()
                        + ">"
                        + event.getNewAmount()
                        + " reset="
                        + event.isReset());
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        } else if (answer.equals("edit")) {
            event.setNewAmount(4);
        }
    }

    /** After {@code delay} ticks. */
    private void then(int delay, Runnable step) {
        steps.add(new Step(delay, null, step));
    }

    /** As soon as {@code ready} holds. */
    private void await(BooleanSupplier ready, Runnable step) {
        steps.add(new Step(TIMEOUT, ready, step));
    }

    private void tick() {
        ticks++;
        Step step = steps.peek();
        if (step == null) {
            return;
        }
        waited++;
        boolean ready = step.ready() != null && step.ready().getAsBoolean();
        if (ready || waited >= step.ticks()) {
            steps.poll();
            waited = 0;
            step.run().run();
        }
    }

    /**
     * Asks the client to act and then to say so: it handles its cues in order, so the console
     * command arrives after what the action sent.
     */
    private void act(Player player, String action) {
        done = false;
        player.sendMessage(action);
        player.sendMessage("wg: console shotdone");
    }

    private void command(String line) {
        Bukkit.dispatchCommand(getServer().getConsoleSender(), line);
    }

    private static int count(Player player, Material material) {
        int total = 0;
        for (ItemStack stack : player.getInventory().getContents()) {
            if (stack != null && stack.getType() == material) {
                total += stack.getAmount();
            }
        }
        return total;
    }

    private static int damage(Player player) {
        ItemStack held = player.getInventory().getItemInMainHand();
        return held.hasItemMeta() && held.getItemMeta() instanceof Damageable meta
                ? meta.getDamage()
                : -1;
    }

    /**
     * A right click with nothing to hold down, for what is thrown at once: the block face lies out
     * of reach, so only the use of the item counts.
     */
    private static String click(float pitch) {
        return String.format(Locale.ROOT, "wg: bucket 0 0 0 1 main 0 %.0f", pitch);
    }

    /** A right click held for a second and a half, for what draws before it is released. */
    private static String cue(float pitch) {
        return String.format(Locale.ROOT, "wg: shoot 0 %.0f", pitch);
    }

    /** One case: a clean bot, its items, the client's action and what it ends with. */
    private void use(
            Player player,
            Location home,
            String label,
            String mode,
            Runnable give,
            String action,
            Material... counted) {
        then(
                1,
                () -> {
                    answer = "";
                    player.getInventory().clear();
                    player.setHealth(20);
                    // A pearl of an earlier case still in the air would move the player under
                    // a later one.
                    player.getWorld()
                            .getEntitiesByClass(Projectile.class)
                            .forEach(Projectile::remove);
                    player.teleport(home);
                    give.run();
                });
        // The client has to confirm the teleport, and a gliding player to be seen to glide.
        then(label.startsWith("boost") ? 10 : 3, () -> {});
        // A pearl (20 ticks) and a wind charge (10) leave a cooldown behind, in which the next use
        // would not throw at all: wait it out, counted from the last throw.
        Material cooling = counted.length > 0 ? counted[0] : null;
        if (cooling == Material.ENDER_PEARL || cooling == Material.WIND_CHARGE) {
            await(() -> ticks - thrownAt.getOrDefault(cooling, -COOLDOWN) >= COOLDOWN, () -> {});
        }
        then(
                1,
                () -> {
                    seen.clear();
                    answer = mode;
                    act(player, action);
                });
        await(() -> done, () -> {});
        if (label.startsWith("struck")) {
            // The arrow still has to fall.
            await(() -> seen.stream().anyMatch(row -> row.startsWith("arrows ")), () -> {});
        }
        then(
                SETTLE,
                () -> {
                    StringBuilder row = new StringBuilder(label).append(':');
                    for (Material material : counted) {
                        row.append(' ')
                                .append(material)
                                .append('=')
                                .append(count(player, material));
                    }
                    Material held = player.getInventory().getItemInMainHand().getType();
                    if (held == Material.TRIDENT) {
                        row.append(" damage=").append(damage(player));
                    }
                    say(row.append(' ').append(new TreeSet<>(seen)).toString());
                    answer = "";
                });
    }

    /**
     * One more use of what the case left in the hand: a loaded crossbow shoots what it holds, and
     * neither server needs an item meta to tell how much that is.
     */
    private void fire(Player player, String label) {
        then(
                1,
                () -> {
                    launched = 0;
                    // Use and no release: an unloaded crossbow only starts to draw.
                    act(player, click(-25));
                });
        await(() -> done, () -> {});
        // A shot would be in the same tick as the use; a few more for it to be told.
        then(SETTLE, () -> say(label + " fired: " + launched));
    }

    private Runnable hand(Player player, Material material, int amount) {
        return () -> player.getInventory().setItemInMainHand(new ItemStack(material, amount));
    }

    private Runnable weapon(Player player, ItemStack weapon) {
        return () -> {
            player.getInventory().setItemInMainHand(weapon.clone());
            player.getInventory().setItem(9, new ItemStack(Material.ARROW, 5));
            player.getInventory().setItem(10, new ItemStack(Material.SPECTRAL_ARROW, 5));
        };
    }

    private void script(Player player) {
        Location home = new Location(player.getWorld(), 8.5, Y + 1, 8.5);
        then(
                5,
                () -> {
                    command("gamerule doMobSpawning false");
                    player.setGameMode(GameMode.CREATIVE);
                    player.teleport(home);
                });
        // The server moves the player's chunks, and so ticks them, only on a movement packet.
        then(5, () -> player.sendMessage("wg: walk 8.5 8.6 xpwalked"));
        await(() -> walked, () -> {});
        then(
                10,
                () -> {
                    command("fill -8 208 -8 24 208 24 minecraft:stone");
                    command("fill -8 209 -8 24 220 24 minecraft:air");
                    player.setGameMode(GameMode.SURVIVAL);
                });
        Material[] thrown = {
            Material.SNOWBALL,
            Material.EGG,
            Material.EXPERIENCE_BOTTLE,
            Material.SPLASH_POTION,
            Material.ENDER_PEARL,
            Material.WIND_CHARGE
        };
        for (Material material : thrown) {
            String name = material.name().toLowerCase(Locale.ROOT);
            for (String mode : new String[] {"accept", "cancel", "keep", "spawn"}) {
                // Potions do not stack.
                int amount = material == Material.SPLASH_POTION ? 1 : 3;
                use(
                        player,
                        home,
                        name + " " + mode,
                        mode,
                        hand(player, material, amount),
                        click(-80),
                        material);
            }
        }
        for (String mode : new String[] {"accept", "cancel", "keep", "spawn"}) {
            // Far away and low, so that it does not come back into the inventory.
            use(
                    player,
                    home,
                    "trident " + mode,
                    mode,
                    hand(player, Material.TRIDENT, 1),
                    cue(-25),
                    Material.TRIDENT);
        }
        for (String mode : new String[] {"accept", "cancel", "keep", "spawn"}) {
            use(
                    player,
                    home,
                    "rocket " + mode,
                    mode,
                    hand(player, Material.FIREWORK_ROCKET, 3),
                    "wg: use 8 208 10 1",
                    Material.FIREWORK_ROCKET);
        }
        // The first of them only gets the client off the ground.
        for (String mode : new String[] {"warmup", "accept", "cancel", "keep"}) {
            use(
                    player,
                    home,
                    "boost " + mode,
                    mode,
                    () -> {
                        player.getInventory().setChestplate(new ItemStack(Material.ELYTRA));
                        player.getInventory()
                                .setItemInMainHand(new ItemStack(Material.FIREWORK_ROCKET, 3));
                        player.teleport(home.clone().add(0, 10, 0));
                        player.setGliding(true);
                    },
                    click(-80),
                    Material.FIREWORK_ROCKET);
        }
        for (String mode : new String[] {"", "cancel-plain", "cancel-all"}) {
            use(
                    player,
                    home,
                    "bow " + (mode.isEmpty() ? "accept" : mode),
                    mode,
                    weapon(player, new ItemStack(Material.BOW)),
                    cue(-25),
                    Material.ARROW,
                    Material.SPECTRAL_ARROW);
        }
        ItemStack multishot = new ItemStack(Material.CROSSBOW);
        ItemMeta meta = multishot.getItemMeta();
        meta.addEnchant(Enchantment.MULTISHOT, 1, true);
        multishot.setItemMeta(meta);
        for (String mode : new String[] {"", "cancel", "keep"}) {
            String name = mode.isEmpty() ? "accept" : mode;
            use(
                    player,
                    home,
                    "crossbow " + name,
                    mode,
                    weapon(player, new ItemStack(Material.CROSSBOW)),
                    cue(-25),
                    Material.ARROW);
            fire(player, "crossbow " + name);
            use(
                    player,
                    home,
                    "multishot " + name,
                    mode,
                    weapon(player, multishot),
                    cue(-25),
                    Material.ARROW);
            fire(player, "multishot " + name);
        }
        for (String mode : new String[] {"", "cancel", "edit"}) {
            use(
                    player,
                    home,
                    "struck " + (mode.isEmpty() ? "accept" : mode),
                    mode,
                    () -> {},
                    // An arrow falling on the bot's head.
                    "wg: console summon minecraft:arrow 8.5 "
                            + (Y + 5)
                            + " 8.6 {Motion:[0d,-1d,0d]}");
        }
        then(
                10,
                () -> {
                    say("done");
                    player.sendMessage("wg: scenario done");
                });
        Bukkit.getScheduler().runTaskTimer(this, this::tick, 1, 1);
    }

    @EventHandler
    public void on(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(BOT)) {
            return;
        }
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            player.sendMessage("wg: welcome");
                            script(player);
                        },
                        40);
    }
}
