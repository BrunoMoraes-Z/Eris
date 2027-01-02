// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.animaldrive;

import io.papermc.paper.event.entity.EntityDyeEvent;
import io.papermc.paper.event.entity.EntityFertilizeEggEvent;
import io.papermc.paper.event.entity.EntityToggleSitEvent;
import io.papermc.paper.event.entity.TameableDeathMessageEvent;
import java.util.ArrayDeque;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.GameRule;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Animals;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.Sheep;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.CreatureSpawnEvent;
import org.bukkit.event.entity.EntityBreedEvent;
import org.bukkit.event.entity.EntityEnterBlockEvent;
import org.bukkit.event.entity.EntityEnterLoveModeEvent;
import org.bukkit.event.entity.SheepDyeWoolEvent;
import org.bukkit.event.entity.SheepRegrowWoolEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 E1): one player feeds, dyes and clicks animals in a pen and a plugin answers the
 * events. Each step reports the distinct events it saw; amounts that differ from Paper on purpose
 * are reported on lines of their own.
 */
public final class AnimalDrivePlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    private final Queue<Runnable> steps = new ArrayDeque<>();
    private final Queue<Wait> waits = new ArrayDeque<>();
    private final Set<String> seen = new TreeSet<>();

    private record Wait(BooleanSupplier ready, int ticks) {}

    // The last click, sent again while the event it should raise does not come.
    private Runnable again;

    private String answer = "none";
    private World world;
    private Location centre;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("animal: " + text);
    }

    private Player bot() {
        return Bukkit.getPlayerExact(BOT);
    }

    private void then(int ticks, Runnable step) {
        waits.add(new Wait(() -> true, ticks));
        steps.add(step);
    }

    /** Runs {@code step} some ticks after an event starting with {@code event} was seen. */
    private void after(String event, int ticks, Runnable step) {
        waits.add(new Wait(() -> saw(event), ticks));
        steps.add(step);
    }

    private boolean saw(String event) {
        return seen.stream().anyMatch(text -> text.startsWith(event));
    }

    private void run() {
        Runnable step = steps.poll();
        if (step == null) {
            return;
        }
        poll(step, waits.poll(), 0);
    }

    /**
     * Waits for the state a step needs, never for a number of ticks alone, and clicks again if the
     * first click brought nothing. After a minute it goes on, and the step reports what it saw.
     */
    private void poll(Runnable step, Wait wait, int waited) {
        if (wait.ready().getAsBoolean() || waited >= 1200) {
            again = null;
            Bukkit.getScheduler()
                    .runTaskLater(
                            this,
                            () -> {
                                step.run();
                                run();
                            },
                            wait.ticks());
            return;
        }
        if (again != null && waited % 60 == 59) {
            again.run();
        }
        Bukkit.getScheduler().runTaskLater(this, () -> poll(step, wait, waited + 1), 1);
    }

    private void dispatch(String command) {
        Bukkit.dispatchCommand(getServer().getConsoleSender(), command);
    }

    private static String name(Entity entity) {
        return entity == null ? "null" : entity.getType().name();
    }

    // --- events -----------------------------------------------------------------------------

    /** Records what happens in the pen; the world around has animals and hives of its own. */
    private void seen(Location where, String text) {
        if (centre != null && where.getWorld() == world && where.distance(centre) < 6) {
            seen.add(text);
        }
    }

    private void seen(Entity about, String text) {
        seen(about.getLocation(), text);
    }

    @EventHandler
    public void onLove(EntityEnterLoveModeEvent event) {
        seen(
                event.getEntity(),
                "love "
                        + name(event.getEntity())
                        + " by="
                        + (event.getHumanEntity() == null
                                ? "null"
                                : event.getHumanEntity().getName())
                        + " ticks="
                        + event.getTicksInLove());
        if (answer.equals("love-cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onBreed(EntityBreedEvent event) {
        seen(
                event.getEntity(),
                "breed "
                        + name(event.getEntity())
                        + " mother="
                        + name(event.getMother())
                        + " father="
                        + name(event.getFather())
                        + " breeder="
                        + (event.getBreeder() == null ? "null" : event.getBreeder().getName())
                        + " with="
                        + (event.getBredWith() == null ? "null" : event.getBredWith().getType())
                        + " xpRolled="
                        + (event.getExperience() >= 1 && event.getExperience() <= 7));
        event.setExperience(3);
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onSpawn(CreatureSpawnEvent event) {
        if (event.getSpawnReason() == CreatureSpawnEvent.SpawnReason.BREEDING) {
            seen(event.getEntity(), "spawn BREEDING " + name(event.getEntity()));
        }
    }

    @EventHandler
    public void onFertilize(EntityFertilizeEggEvent event) {
        seen(
                event.getMother(),
                "fertilize "
                        + name(event.getMother())
                        + " "
                        + name(event.getFather())
                        + " breeder="
                        + (event.getBreeder() == null ? "null" : event.getBreeder().getName())
                        + " with="
                        + (event.getBredWith() == null ? "null" : event.getBredWith().getType()));
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onDye(EntityDyeEvent event) {
        seen(
                event.getEntity(),
                (event instanceof SheepDyeWoolEvent ? "wool " : "dye ")
                        + name(event.getEntity())
                        + " "
                        + event.getColor()
                        + (event.getEntity() instanceof Sheep sheep
                                ? " was=" + sheep.getColor()
                                : "")
                        + " by="
                        + (event.getPlayer() == null ? "null" : event.getPlayer().getName()));
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        } else if (answer.equals("edit")) {
            event.setColor(org.bukkit.DyeColor.LIME);
        }
    }

    @EventHandler
    public void onRegrow(SheepRegrowWoolEvent event) {
        seen(event.getEntity(), "regrow " + name(event.getEntity()));
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onSit(EntityToggleSitEvent event) {
        seen(event.getEntity(), "sit " + name(event.getEntity()) + " " + event.getSittingState());
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onPetDeath(TameableDeathMessageEvent event) {
        seen(event.getEntity(), "petdeath " + name(event.getEntity()));
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        } else if (answer.equals("edit")) {
            event.deathMessage(Component.text("the pet sleeps"));
        }
    }

    @EventHandler
    public void onEnterBlock(EntityEnterBlockEvent event) {
        seen(
                event.getBlock().getLocation(),
                "enter " + name(event.getEntity()) + " " + event.getBlock().getType());
        if (answer.equals("cancel")) {
            event.setCancelled(true);
        }
    }

    // --- scenario ---------------------------------------------------------------------------

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        if (!event.getPlayer().getName().equals(BOT)) {
            return;
        }
        Player player = event.getPlayer();
        world = player.getWorld();
        Location spawn = player.getLocation();
        centre =
                new Location(
                        world, spawn.getBlockX() + 0.5, 150, spawn.getBlockZ() + 0.5, 0.0F, 0.0F);
        player.sendMessage("wg: welcome");
        then(
                20,
                () -> {
                    world.setGameRule(GameRule.DO_MOB_SPAWNING, false);
                    world.setGameRule(GameRule.DO_DAYLIGHT_CYCLE, false);
                    world.setGameRule(GameRule.SHOW_DEATH_MESSAGES, true);
                    world.setTime(1000);
                    pen();
                    player.teleport(centre);
                    player.setGameMode(GameMode.SURVIVAL);
                });
        script();
        run();
    }

    /** A grass floor with walls and a roof: nothing walks or flies away. */
    private void pen() {
        int x = centre.getBlockX();
        int z = centre.getBlockZ();
        for (int dx = -3; dx <= 3; dx++) {
            for (int dz = -3; dz <= 3; dz++) {
                world.getBlockAt(x + dx, 149, z + dz).setType(Material.GRASS_BLOCK, false);
                boolean wall = Math.abs(dx) == 3 || Math.abs(dz) == 3;
                world.getBlockAt(x + dx, 153, z + dz).setType(Material.GLASS, false);
                for (int dy = 0; dy < 3; dy++) {
                    world.getBlockAt(x + dx, 150 + dy, z + dz)
                            .setType(wall ? Material.GLASS : Material.AIR, false);
                }
            }
        }
    }

    private Entity spawn(int dx, int dz, EntityType type) {
        return world.spawnEntity(centre.clone().add(dx, 0, dz), type);
    }

    private Entity still(int dx, int dz, EntityType type) {
        Entity entity = spawn(dx, dz, type);
        ((LivingEntity) entity).setAI(false);
        return entity;
    }

    private void clear() {
        for (Entity entity : world.getNearbyEntities(centre, 8, 8, 8)) {
            if (!(entity instanceof Player)) {
                entity.remove();
            }
        }
    }

    private void interact(Entity entity, ItemStack held) {
        int id = entity.getEntityId();
        again =
                () -> {
                    bot().getInventory().setItemInMainHand(held.clone());
                    bot().sendMessage("wg: click " + id);
                };
        again.run();
    }

    private int held() {
        return bot().getInventory().getItemInMainHand().getAmount();
    }

    private int count(EntityType type) {
        int count = 0;
        for (Entity entity : world.getNearbyEntities(centre, 8, 8, 8)) {
            if (entity.getType() == type && !entity.isDead()) {
                count++;
            }
        }
        return count;
    }

    private void begin(String how) {
        answer = how;
        seen.clear();
        clear();
    }

    private void report(String label) {
        say(label + ": events=" + seen);
        seen.clear();
    }

    private void script() {
        love("love accept", "none");
        love("love cancel", "love-cancel");
        breed("breed accept", "none");
        breed("breed cancel", "cancel");
        turtle("eggs accept", "none");
        turtle("eggs cancel", "cancel");
        wool("wool accept", "none", Material.BLUE_DYE, Material.BLUE_DYE);
        wool("wool edit", "edit", Material.BLUE_DYE, Material.LIME_DYE);
        wool("wool cancel", "cancel", Material.BLUE_DYE, Material.BLUE_DYE);
        regrow("regrow accept", "none");
        regrow("regrow cancel", "cancel");
        pet("pet accept", "none");
        pet("pet cancel", "cancel");
        pet("pet edit", "edit");
        bees("bee cancel", "cancel");
        bees("bee accept", "none");
        then(
                1,
                () -> {
                    clear();
                    bot().sendMessage("wg: scenario done");
                });
    }

    private void love(String label, String how) {
        Entity[] cow = new Entity[1];
        then(
                10,
                () -> {
                    begin(how);
                    cow[0] = still(1, 1, EntityType.COW);
                });
        then(5, () -> interact(cow[0], new ItemStack(Material.WHEAT, 3)));
        after(
                "love ",
                10,
                () -> {
                    say("amount " + label + " wheat=" + held());
                    report(label);
                });
    }

    private void breed(String label, String how) {
        Entity[] cows = new Entity[2];
        then(
                10,
                () -> {
                    begin(how);
                    cows[0] = spawn(1, 1, EntityType.COW);
                    cows[1] = spawn(-1, 1, EntityType.COW);
                });
        then(5, () -> interact(cows[0], new ItemStack(Material.WHEAT, 2)));
        after("love ", 5, () -> interact(cows[1], new ItemStack(Material.WHEAT, 2)));
        after(
                "breed ",
                20,
                () -> {
                    say(label + ": cows=" + count(EntityType.COW));
                    report(label);
                    clear();
                });
    }

    private void turtle(String label, String how) {
        Entity[] turtles = new Entity[2];
        then(
                10,
                () -> {
                    begin(how);
                    turtles[0] = spawn(1, 1, EntityType.TURTLE);
                    turtles[1] = spawn(-1, 1, EntityType.TURTLE);
                });
        then(5, () -> interact(turtles[0], new ItemStack(Material.SEAGRASS, 2)));
        after("love ", 5, () -> interact(turtles[1], new ItemStack(Material.SEAGRASS, 2)));
        after(
                "fertilize ",
                20,
                () -> {
                    report(label);
                    clear();
                });
    }

    private void wool(String label, String how, Material dye, Material after) {
        Entity[] sheep = new Entity[1];
        then(
                10,
                () -> {
                    begin(how);
                    sheep[0] = whiteSheep();
                });
        then(5, () -> interact(sheep[0], new ItemStack(dye, 3)));
        after(
                "wool ",
                10,
                () -> {
                    say("amount " + label + " dye=" + held());
                    say(label + ": colour=" + ((Sheep) sheep[0]).getColor());
                    report(label);
                    // The colour it got takes no second dye, so it raises nothing.
                    answer = "none";
                });
        then(1, () -> interact(sheep[0], new ItemStack(after, 3)));
        if (how.equals("cancel")) {
            after("wool ", 10, () -> report(label + " again"));
        } else {
            // Nothing is expected: only time can show it.
            then(20, () -> report(label + " again"));
        }
    }

    /** A sheep of a known colour: a spawned one takes a random one. */
    private Entity whiteSheep() {
        Location at = centre.clone().add(1, 0, 1);
        dispatch(
                "summon minecraft:sheep "
                        + at.getX()
                        + " 150 "
                        + at.getZ()
                        + " {Color:0b,NoAI:1b}");
        return world.getNearbyEntities(centre, 8, 8, 8).stream()
                .filter(entity -> entity.getType() == EntityType.SHEEP && !entity.isDead())
                .findFirst()
                .orElseThrow();
    }

    private void regrow(String label, String how) {
        then(
                10,
                () -> {
                    begin(how);
                    // A lamb grazes often.
                    ((Animals) spawn(1, 1, EntityType.SHEEP)).setBaby();
                });
        after(
                "regrow ",
                5,
                () -> {
                    report(label);
                    clear();
                    pen();
                });
    }

    private void pet(String label, String how) {
        UUID[] owner = new UUID[1];
        then(
                10,
                () -> {
                    begin(how);
                    owner[0] = bot().getUniqueId();
                    long most = owner[0].getMostSignificantBits();
                    long least = owner[0].getLeastSignificantBits();
                    Location at = centre.clone().add(1, 0, 1);
                    dispatch(
                            "summon minecraft:wolf "
                                    + at.getX()
                                    + " 150 "
                                    + at.getZ()
                                    + " {Owner:[I;"
                                    + (int) (most >> 32)
                                    + ","
                                    + (int) most
                                    + ","
                                    + (int) (least >> 32)
                                    + ","
                                    + (int) least
                                    + "]}");
                });
        then(20, () -> interact(wolf(), new ItemStack(Material.BLUE_DYE, 1)));
        after(
                "dye ",
                5,
                () -> {
                    report(label + " collar");
                    interact(wolf(), new ItemStack(Material.AIR));
                });
        after(
                "sit ",
                20,
                () -> {
                    report(label + " sit");
                    ((LivingEntity) wolf()).setHealth(0);
                });
        after("petdeath ", 20, () -> report(label + " death"));
    }

    private Entity wolf() {
        return world.getNearbyEntities(centre, 8, 8, 8).stream()
                .filter(entity -> entity.getType() == EntityType.WOLF && !entity.isDead())
                .findFirst()
                .orElseThrow();
    }

    private void bees(String label, String how) {
        then(
                10,
                () -> {
                    begin(how);
                    world.setTime(14000);
                    int x = centre.getBlockX() + 1;
                    int z = centre.getBlockZ() + 2;
                    world.getBlockAt(x, 150, z).setType(Material.BEEHIVE, false);
                    dispatch(
                            "summon minecraft:bee "
                                    + (x + 0.5)
                                    + " 150.2 "
                                    + (z - 0.4)
                                    + " {hive_pos:[I;"
                                    + x
                                    + ",150,"
                                    + z
                                    + "]}");
                });
        after(
                "enter ",
                20,
                () -> {
                    say(label + ": bees=" + count(EntityType.BEE));
                    report(label);
                    clear();
                    world.getBlockAt(centre.getBlockX() + 1, 150, centre.getBlockZ() + 2)
                            .setType(Material.AIR, false);
                    world.setTime(1000);
                });
    }
}
