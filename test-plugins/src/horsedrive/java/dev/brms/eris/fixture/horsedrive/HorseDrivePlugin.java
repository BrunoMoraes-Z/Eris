// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.horsedrive;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Beacon;
import org.bukkit.block.Block;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.AbstractHorse;
import org.bukkit.entity.Bat;
import org.bukkit.entity.DragonFireball;
import org.bukkit.entity.ElderGuardian;
import org.bukkit.entity.EnderDragon;
import org.bukkit.entity.Entity;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.Evoker;
import org.bukkit.entity.Illusioner;
import org.bukkit.entity.MagmaCube;
import org.bukkit.entity.Piglin;
import org.bukkit.entity.PufferFish;
import org.bukkit.entity.Sheep;
import org.bukkit.entity.Shulker;
import org.bukkit.entity.SkeletonHorse;
import org.bukkit.entity.Slime;
import org.bukkit.entity.Strider;
import org.bukkit.entity.Tameable;
import org.bukkit.entity.Turtle;
import org.bukkit.entity.Vehicle;
import org.bukkit.entity.Warden;
import org.bukkit.entity.Witch;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntitySpawnEvent;
import org.bukkit.inventory.AbstractHorseInventory;
import org.bukkit.inventory.ArmoredHorseInventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.LlamaInventory;
import org.bukkit.inventory.SaddledHorseInventory;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (ADR-071 W2, ADR-057 track 5): {@code /horsedrive} spawns each vanilla horse, calls the
 * members of {@code AbstractHorse} and of its inventory and prints each answer, or the class of
 * what was thrown, one line a horse. Everything about one horse happens in one tick.
 */
@SuppressWarnings({"deprecation", "removal"}) // the members plugins still call
public final class HorseDrivePlugin extends JavaPlugin implements Listener {

    /** The other types of ADR-071 W2 and the interface each must have. */
    private static final Map<EntityType, Class<? extends Entity>> MOBS = mobs();

    private static Map<EntityType, Class<? extends Entity>> mobs() {
        Map<EntityType, Class<? extends Entity>> types = new LinkedHashMap<>();
        types.put(EntityType.SLIME, Slime.class);
        types.put(EntityType.MAGMA_CUBE, MagmaCube.class);
        types.put(EntityType.TURTLE, Turtle.class);
        types.put(EntityType.WITCH, Witch.class);
        types.put(EntityType.WARDEN, Warden.class);
        types.put(EntityType.PIGLIN, Piglin.class);
        types.put(EntityType.ENDER_DRAGON, EnderDragon.class);
        types.put(EntityType.DRAGON_FIREBALL, DragonFireball.class);
        types.put(EntityType.SHEEP, Sheep.class);
        types.put(EntityType.STRIDER, Strider.class);
        types.put(EntityType.SHULKER, Shulker.class);
        types.put(EntityType.PUFFERFISH, PufferFish.class);
        types.put(EntityType.ELDER_GUARDIAN, ElderGuardian.class);
        types.put(EntityType.BAT, Bat.class);
        types.put(EntityType.EVOKER, Evoker.class);
        types.put(EntityType.ILLUSIONER, Illusioner.class);
        types.put(EntityType.SKELETON_HORSE, SkeletonHorse.class);
        types.put(EntityType.HORSE, AbstractHorse.class);
        return types;
    }

    /** The entities the spawn event handed out, by id. */
    private final Map<UUID, Entity> told = new HashMap<>();

    @EventHandler
    public void onSpawn(EntitySpawnEvent event) {
        told.put(event.getEntity().getUniqueId(), event.getEntity());
    }

    private static final List<EntityType> HORSES =
            List.of(
                    EntityType.HORSE,
                    EntityType.DONKEY,
                    EntityType.MULE,
                    EntityType.SKELETON_HORSE,
                    EntityType.ZOMBIE_HORSE,
                    EntityType.LLAMA,
                    EntityType.TRADER_LLAMA,
                    EntityType.CAMEL);

    private final List<String> answers = new ArrayList<>();

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("horses: " + text);
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        World world = getServer().getWorlds().get(0);
        Location at = world.getSpawnLocation().add(0.5, 40, 0.5);
        for (EntityType type : HORSES) {
            Entity spawned = world.spawnEntity(at, type);
            drive(spawned);
            spawned.remove();
            say(type.name() + ": " + String.join(";", answers) + ";");
            answers.clear();
        }
        if (args.length > 0) {
            say("facade=" + getServer().getClass().getSimpleName().equals("CraftServer"));
        }
        for (Map.Entry<EntityType, Class<? extends Entity>> mob : MOBS.entrySet()) {
            mob(world, at, mob.getKey(), mob.getValue());
        }
        Block block = at.getBlock();
        block.setType(Material.BEACON);
        say("BEACON: state=" + (block.getState() instanceof Beacon));
        block.setType(Material.AIR);
        say("done yes");
        return true;
    }

    private void mob(World world, Location at, EntityType type, Class<? extends Entity> api) {
        told.clear();
        Entity spawned = world.spawnEntity(at, type);
        UUID id = spawned.getUniqueId();
        boolean listed =
                world.getEntities().stream()
                        .anyMatch(e -> e.getUniqueId().equals(id) && api.isInstance(e));
        say(
                "mob "
                        + type.name()
                        + ": returned="
                        + api.isInstance(spawned)
                        + " listed="
                        + listed
                        + " event="
                        + api.isInstance(told.get(id))
                        + " type="
                        + spawned.getType());
        spawned.remove();
    }

    private void drive(Entity entity) {
        answers.add(
                "shape horse="
                        + (entity instanceof AbstractHorse)
                        + " tameable="
                        + (entity instanceof Tameable)
                        + " vehicle="
                        + (entity instanceof Vehicle)
                        + " holder="
                        + (entity instanceof InventoryHolder)
                        + " type="
                        + entity.getType());
        if (!(entity instanceof AbstractHorse horse)) {
            return;
        }
        report("variant", () -> horse.getVariant());
        report("set-variant", () -> run(() -> horse.setVariant(horse.getVariant())));
        report("set temper", () -> run(() -> horse.setDomestication(5)));
        report("temper", () -> horse.getDomestication());
        report("max", () -> horse.getMaxDomestication());
        report("set max", () -> run(() -> horse.setMaxDomestication(50)));
        report("max", () -> horse.getMaxDomestication());
        report("temper over", () -> run(() -> horse.setDomestication(51)));
        report("temper under", () -> run(() -> horse.setDomestication(-1)));
        report("max zero", () -> run(() -> horse.setMaxDomestication(0)));
        report("jump negative", () -> run(() -> horse.setJumpStrength(-1)));
        report("set jump", () -> run(() -> horse.setJumpStrength(0.8)));
        report("jump", () -> horse.getJumpStrength());
        report("grass", () -> horse.isEatingGrass() + " " + horse.isEatingHaystack());
        report("set grass", () -> run(() -> horse.setEatingGrass(true)));
        report("grass", () -> horse.isEatingGrass() + " " + horse.isEatingHaystack());
        report("set rearing", () -> run(() -> horse.setRearing(true)));
        report("rearing", () -> horse.isRearing());
        report("set mouth", () -> run(() -> horse.setEating(true)));
        report("mouth", () -> horse.isEating());
        report("tamed", () -> horse.isTamed() + " owner=" + horse.getOwner());
        report("set tamed", () -> run(() -> horse.setTamed(true)));
        report("tamed", () -> horse.isTamed());
        report("inventory", () -> describe(horse.getInventory(), horse));
        report(
                "saddle",
                () -> {
                    AbstractHorseInventory inventory = horse.getInventory();
                    inventory.setSaddle(new ItemStack(Material.SADDLE));
                    ItemStack saddle = horse.getInventory().getSaddle();
                    ItemStack first = horse.getInventory().getItem(0);
                    return (saddle == null ? null : saddle.getType())
                            + " "
                            + (first == null ? null : first.getType());
                });
    }

    private static String describe(AbstractHorseInventory inventory, AbstractHorse horse) {
        return inventory.getSize()
                + " "
                + inventory.getType()
                + " saddled="
                + (inventory instanceof SaddledHorseInventory)
                + " armored="
                + (inventory instanceof ArmoredHorseInventory)
                + " llama="
                + (inventory instanceof LlamaInventory)
                + " holder="
                + horse.getUniqueId().equals(uuid(inventory.getHolder()));
    }

    private static Object uuid(InventoryHolder holder) {
        return holder instanceof Entity entity ? entity.getUniqueId() : null;
    }

    private static String run(Runnable write) {
        write.run();
        return "ok";
    }

    private void report(String name, Supplier<Object> read) {
        try {
            answers.add(name + "=" + read.get());
        } catch (Throwable thrown) {
            answers.add(name + " threw " + thrown.getClass().getSimpleName());
        }
    }
}
