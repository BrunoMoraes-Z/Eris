// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.itemusedrive;

import io.papermc.paper.event.block.PlayerShearBlockEvent;
import io.papermc.paper.event.player.PlayerNameEntityEvent;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Item;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDropItemEvent;
import org.bukkit.event.entity.EntityPlaceEvent;
import org.bukkit.event.player.PlayerBucketEntityEvent;
import org.bukkit.event.player.PlayerHarvestBlockEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 track I4): when {@code ErisBot} joins, it buckets a fish, picks berries, shears
 * a pumpkin and a hive, names mobs, places entities and breaks a boat. The plugin records the
 * events and what is left in the world, the hand and the block. It calls no event. Nothing compared
 * is random.
 */
public final class ItemUseDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final int Y = 208;

    private final Collection<String> seen = new TreeSet<>();
    private final Deque<Runnable> steps = new ArrayDeque<>();
    private final Deque<Integer> waits = new ArrayDeque<>();

    private World world;
    private int x;
    private int z;
    private String answer = "";
    private Entity target;
    private Entity other;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("itemuse: " + text);
    }

    private static String describe(ItemStack item) {
        return item.getType() + "x" + item.getAmount();
    }

    private static String plain(Component component) {
        return component == null
                ? "none"
                : PlainTextComponentSerializer.plainText().serialize(component);
    }

    private void replace(List<ItemStack> items) {
        if (answer.equals("edit")) {
            items.clear();
            items.add(new ItemStack(Material.DIAMOND, 2));
        }
    }

    @EventHandler
    public void on(PlayerBucketEntityEvent event) {
        seen.add(
                event.getClass().getSimpleName()
                        + " "
                        + event.getEntity().getType()
                        + " "
                        + describe(event.getOriginalBucket())
                        + " -> "
                        + describe(event.getEntityBucket())
                        + " hand="
                        + event.getHand());
        if (answer.equals("edit")) {
            ItemStack bucket = event.getEntityBucket();
            ItemMeta meta = bucket.getItemMeta();
            meta.displayName(Component.text("Edited"));
            bucket.setItemMeta(meta);
        } else if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerHarvestBlockEvent event) {
        seen.add(
                "harvest "
                        + event.getHarvestedBlock().getType()
                        + " hand="
                        + event.getHand()
                        + " types="
                        + event.getItemsHarvested().stream().map(ItemStack::getType).toList());
        replace(event.getItemsHarvested());
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerShearBlockEvent event) {
        seen.add(
                "shear "
                        + event.getBlock().getType()
                        + " item="
                        + event.getItem().getType()
                        + " hand="
                        + event.getHand()
                        + " drops="
                        + event.getDrops().stream().map(ItemUseDrivePlugin::describe).toList());
        replace(event.getDrops());
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(PlayerNameEntityEvent event) {
        seen.add(
                "name "
                        + event.getEntity().getType()
                        + " "
                        + plain(event.getName())
                        + " persistent="
                        + event.isPersistent());
        if (answer.equals("edit")) {
            event.setName(Component.text("Max"));
            event.setPersistent(false);
        } else if (answer.equals("other")) {
            event.setEntity((LivingEntity) other);
        } else if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(EntityPlaceEvent event) {
        seen.add(
                "place "
                        + event.getEntityType()
                        + " on "
                        + event.getBlock().getType()
                        + " face="
                        + event.getBlockFace()
                        + " hand="
                        + event.getHand()
                        + " player="
                        + (event.getPlayer() != null));
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void on(EntityDropItemEvent event) {
        seen.add(
                "drop "
                        + event.getEntity().getType()
                        + " "
                        + describe(event.getItemDrop().getItemStack()));
        if (answer.equals("edit")) {
            event.getItemDrop().setItemStack(new ItemStack(Material.DIAMOND, 2));
        } else if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    private void then(int ticks, Runnable step) {
        waits.add(ticks);
        steps.add(step);
    }

    private void run() {
        Runnable step = steps.poll();
        if (step == null) {
            return;
        }
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            step.run();
                            run();
                        },
                        waits.poll());
    }

    private Block at(int dx, int dy, int dz) {
        return world.getBlockAt(x + dx, Y + 1 + dy, z + dz);
    }

    private Collection<Entity> nearby() {
        return world.getNearbyEntities(at(0, 0, 0).getLocation(), 6, 4, 6);
    }

    private static Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    private void reset() {
        answer = "";
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -3; dz <= 2; dz++) {
                for (int dy = 0; dy <= 2; dy++) {
                    at(dx, dy, dz).setType(Material.AIR, false);
                }
                at(dx, -1, dz).setType(Material.STONE, false);
            }
        }
        for (Entity entity : nearby()) {
            if (!(entity instanceof Player)) {
                entity.remove();
            }
        }
        bot().getInventory().clear();
        seen.clear();
    }

    private Map<String, Integer> out() {
        Map<String, Integer> items = new TreeMap<>();
        for (Entity entity : nearby()) {
            if (entity instanceof Item item) {
                add(items, item.getItemStack());
            }
        }
        int hand = bot().getInventory().getHeldItemSlot();
        for (int slot = 0; slot < 36; slot++) {
            ItemStack item = bot().getInventory().getItem(slot);
            if (slot != hand && item != null) {
                add(items, item);
            }
        }
        return items;
    }

    private static void add(Map<String, Integer> items, ItemStack item) {
        items.merge(item.getType().name(), item.getAmount(), Integer::sum);
    }

    private String held() {
        ItemStack item = bot().getInventory().getItemInMainHand();
        if (item.getType().isAir()) {
            return "nothing";
        }
        ItemMeta meta = item.getItemMeta();
        String name =
                meta != null && meta.hasDisplayName() ? " '" + plain(meta.displayName()) + "'" : "";
        return describe(item) + name;
    }

    private String entities() {
        List<String> out = new ArrayList<>();
        for (Entity entity : nearby()) {
            if (!(entity instanceof Player) && !(entity instanceof Item)) {
                Component custom = entity.customName();
                String name = custom == null ? "" : " " + plain(custom);
                out.add(entity.getType() + name);
            }
        }
        out.sort(null);
        return out.toString();
    }

    private void report(String label, int after, Supplier<String> left) {
        then(
                after,
                () -> {
                    say(
                            label
                                    + ": hand="
                                    + held()
                                    + " out="
                                    + out()
                                    + " entities="
                                    + entities()
                                    + " "
                                    + left.get()
                                    + " events="
                                    + seen);
                    seen.clear();
                });
    }

    /** A step that sets the scene with the answer {@code how}. */
    private void set(String how, Runnable scene) {
        then(
                2,
                () -> {
                    reset();
                    answer = how;
                    scene.run();
                });
    }

    private void click(Block block, ItemStack held, int face) {
        bot().getInventory().setItemInMainHand(held);
        bot().sendMessage(
                        "wg: use "
                                + block.getX()
                                + " "
                                + block.getY()
                                + " "
                                + block.getZ()
                                + " "
                                + face);
    }

    private void interact(Entity entity, ItemStack held) {
        bot().getInventory().setItemInMainHand(held);
        bot().sendMessage("wg: click " + entity.getEntityId());
    }

    private Entity spawn(int dx, int dz, EntityType type) {
        Entity entity = world.spawnEntity(at(dx, 0, dz).getLocation().add(0.5, 0, 0.5), type);
        if (entity instanceof LivingEntity living) {
            living.setAI(false);
        }
        return entity;
    }

    private void fish(String label, String how, EntityType type) {
        set(
                how,
                () -> {
                    at(0, 0, 1).setType(Material.WATER, false);
                    target = spawn(0, 1, type);
                });
        then(10, () -> interact(target, new ItemStack(Material.WATER_BUCKET)));
        report(label, 10, () -> "");
    }

    private void pick(String label, String how, Material plant, String data) {
        set(
                how,
                () -> {
                    at(0, -1, 0)
                            .setType(
                                    plant == Material.CAVE_VINES
                                            ? Material.STONE
                                            : Material.GRASS_BLOCK,
                                    false);
                    if (plant == Material.CAVE_VINES) {
                        at(0, 1, 0).setType(Material.STONE, false);
                    }
                    at(0, 0, 0).setBlockData(Bukkit.createBlockData(data), false);
                });
        then(5, () -> click(at(0, 0, 0), new ItemStack(Material.AIR), 3));
        report(label, 10, () -> "block=" + at(0, 0, 0).getBlockData().getAsString());
    }

    private void shear(String label, String how, String data) {
        set(how, () -> at(0, 0, 0).setBlockData(Bukkit.createBlockData(data), false));
        then(5, () -> click(at(0, 0, 0), new ItemStack(Material.SHEARS), 3));
        report(label, 10, () -> "block=" + at(0, 0, 0).getType());
    }

    private void name(String label, String how) {
        set(
                how,
                () -> {
                    target = spawn(0, 1, EntityType.COW);
                    other = spawn(1, 0, EntityType.PIG);
                });
        then(
                10,
                () -> {
                    ItemStack tags = new ItemStack(Material.NAME_TAG, 3);
                    ItemMeta meta = tags.getItemMeta();
                    meta.displayName(Component.text("Rex"));
                    tags.setItemMeta(meta);
                    interact(target, tags);
                });
        report(label, 10, () -> "");
    }

    private void place(String label, String how, Material item, Material on) {
        set(
                how,
                () -> {
                    if (on == Material.RAIL) {
                        at(0, 0, 0).setType(Material.RAIL, false);
                    } else {
                        at(0, -1, 0).setType(on, false);
                    }
                });
        then(
                5,
                () ->
                        click(
                                on == Material.RAIL ? at(0, 0, 0) : at(0, -1, 0),
                                new ItemStack(item, 2),
                                1));
        report(label, 10, () -> "");
    }

    private void boat(String label, String how) {
        set(how, () -> {});
        then(
                5,
                () -> {
                    Block floor = at(0, -1, 1);
                    bot().getInventory().setItemInMainHand(new ItemStack(Material.OAK_BOAT));
                    bot().sendMessage(
                                    "wg: bucket "
                                            + floor.getX()
                                            + " "
                                            + floor.getY()
                                            + " "
                                            + floor.getZ()
                                            + " 1 main 180 35");
                });
        // The client reads what the server sends between its two packets, so the use lands late.
        report(label, 60, () -> "");
    }

    private void broken(String label, String how) {
        set(
                how,
                () -> {
                    target = spawn(0, 1, EntityType.BOAT);
                    bot().getInventory().setItemInMainHand(new ItemStack(Material.DIAMOND_SWORD));
                });
        // The attack strength of a sword just taken in hand is too low to break a boat.
        then(30, () -> bot().sendMessage("wg: attack " + target.getEntityId() + " 1"));
        report(label, 10, () -> "");
    }

    private void script() {
        fish("cod none", "", EntityType.COD);
        fish("cod cancel", "cancel", EntityType.COD);
        fish("cod edit", "edit", EntityType.COD);
        fish("axolotl none", "", EntityType.AXOLOTL);
        String vines = "minecraft:cave_vines[berries=true]";
        pick("vines none", "", Material.CAVE_VINES, vines);
        pick("vines cancel", "cancel", Material.CAVE_VINES, vines);
        pick("vines edit", "edit", Material.CAVE_VINES, vines);
        String bush = "minecraft:sweet_berry_bush[age=3]";
        pick("bush cancel", "cancel", Material.SWEET_BERRY_BUSH, bush);
        pick("bush edit", "edit", Material.SWEET_BERRY_BUSH, bush);
        shear("pumpkin none", "", "minecraft:pumpkin");
        shear("pumpkin cancel", "cancel", "minecraft:pumpkin");
        shear("pumpkin edit", "edit", "minecraft:pumpkin");
        String hive = "minecraft:beehive[honey_level=5]";
        shear("hive none", "", hive);
        shear("hive cancel", "cancel", hive);
        shear("hive edit", "edit", hive);
        name("name none", "");
        name("name cancel", "cancel");
        name("name edit", "edit");
        name("name other", "other");
        place("stand none", "", Material.ARMOR_STAND, Material.STONE);
        place("stand cancel", "cancel", Material.ARMOR_STAND, Material.STONE);
        place("crystal none", "", Material.END_CRYSTAL, Material.OBSIDIAN);
        place("crystal cancel", "cancel", Material.END_CRYSTAL, Material.OBSIDIAN);
        place("cart none", "", Material.MINECART, Material.RAIL);
        place("cart cancel", "cancel", Material.MINECART, Material.RAIL);
        boat("boat none", "");
        boat("boat cancel", "cancel");
        broken("broken none", "");
        broken("broken cancel", "cancel");
        broken("broken edit", "edit");
        then(1, () -> bot().sendMessage("wg: scenario done"));
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        Player player = event.getPlayer();
        world = player.getWorld();
        x = player.getLocation().getBlockX();
        z = player.getLocation().getBlockZ();
        player.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    world.setGameRule(org.bukkit.GameRule.DO_MOB_SPAWNING, false);
                    for (int dx = -2; dx <= 2; dx++) {
                        for (int dz = -3; dz <= 3; dz++) {
                            at(dx, -1, dz).setType(Material.STONE, false);
                        }
                    }
                    // Near enough to click, too far to pick up what drops.
                    player.teleport(at(0, 0, 3).getLocation().add(0.5, 0, 0.5));
                    player.setGameMode(GameMode.SURVIVAL);
                });
        script();
        run();
    }
}
