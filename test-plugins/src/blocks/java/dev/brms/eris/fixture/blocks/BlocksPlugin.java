// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.blocks;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.EntityType;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;

/**
 * Fixture (M3, blocks half): when {@code ErisBot} joins it walks through material facts of blocks,
 * block data, world functions, reads and writes of blocks (including a block entity block), the
 * border, spawning and the Player basics, and reports every observation as a console line {@code
 * blocks: ...}. Only vanilla content is used, because the Paper reference has no mods. Nothing
 * printed depends on a UUID, a time or a hash code; the world seed is fixed by the harness.
 */
@SuppressWarnings({"deprecation", "removal"})
public final class BlocksPlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    // High in the air, over the spawn: nothing else is built there.
    private static final int Y = 250;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("blocks: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(BOT)) {
            return;
        }
        player.sendMessage("blocks: welcome");
        step("materials", 10L, this::materials);
        step("data", 20L, this::data);
        step("world", 30L, () -> world(player));
        step("read", 40L, () -> reads(player));
        step("write", 50L, () -> writes(player));
        step("border", 60L, this::border);
        step("spawn", 70L, () -> spawns(player));
        step("player", 80L, () -> basics(player));
        Bukkit.getScheduler()
                .runTaskLater(this, () -> player.sendMessage("blocks: scenario done"), 100L);
    }

    /** A file {@code plugins/Blocks/skip-<step>} turns a step off to narrow a difference down. */
    private void step(String name, long delay, Runnable action) {
        if (new java.io.File(getDataFolder(), "skip-" + name).exists()) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(this, action, delay);
    }

    private static String safe(java.util.function.Supplier<Object> supplier) {
        try {
            return String.valueOf(supplier.get());
        } catch (Throwable t) {
            return t.getClass().getSimpleName();
        }
    }

    private void materials() {
        List<Material> list =
                List.of(
                        Material.STONE,
                        Material.DIRT,
                        Material.AIR,
                        Material.CAVE_AIR,
                        Material.WATER,
                        Material.LAVA,
                        Material.OAK_SLAB,
                        Material.OAK_LOG,
                        Material.CHEST,
                        Material.GLASS,
                        Material.OAK_LEAVES,
                        Material.TORCH,
                        Material.OAK_SIGN,
                        Material.COBWEB,
                        Material.SAND,
                        Material.DIAMOND,
                        Material.STICK);
        StringBuilder facts = new StringBuilder();
        for (Material material : list) {
            facts.append(material.name())
                    .append(':')
                    .append(material.isBlock() ? 'B' : '-')
                    .append(material.isSolid() ? 'S' : '-')
                    .append(material.isAir() ? 'A' : '-')
                    .append(material.isOccluding() ? 'O' : '-')
                    .append(' ');
        }
        say("materials " + facts.toString().trim());
        say(
                "block types stone="
                        + Material.STONE.asBlockType().getKey()
                        + " item="
                        + Material.STONE.asBlockType().hasItemType()
                        + " hardness="
                        + Material.STONE.asBlockType().getHardness()
                        + " blast="
                        + Material.STONE.asBlockType().getBlastResistance()
                        + " obsidian="
                        + Material.OBSIDIAN.asBlockType().getHardness());
    }

    private void data() {
        BlockData log = Bukkit.createBlockData("minecraft:oak_log[axis=x]");
        BlockData plain = Material.OAK_LOG.createBlockData();
        say(
                "data log="
                        + log.getAsString()
                        + " hidden="
                        + log.getAsString(true)
                        + " plain="
                        + plain.getAsString()
                        + " plainHidden="
                        + plain.getAsString(true)
                        + " material="
                        + log.getMaterial());
        say(
                "data matches="
                        + log.matches(plain)
                        + " "
                        + Bukkit.createBlockData("oak_log").matches(plain)
                        + " "
                        + plain.matches(log)
                        + " merged="
                        + plain.merge(log).getAsString()
                        + " equals="
                        + log.equals(log.clone()));
        say(
                "data slab="
                        + Bukkit.createBlockData("oak_slab[type=top]").getAsString()
                        + " chest="
                        + Material.CHEST.createBlockData().getAsString()
                        + " water="
                        + Bukkit.createBlockData("water[level=3]").getAsString()
                        + " occluding="
                        + Material.STONE.createBlockData().isOccluding()
                        + "/"
                        + Material.GLASS.createBlockData().isOccluding());
        say(
                "data invalid="
                        + safe(() -> Bukkit.createBlockData("minecraft:oak_log[axis=q]"))
                        + " "
                        + safe(() -> Bukkit.createBlockData("minecraft:nothing"))
                        + " "
                        + safe(() -> Material.DIAMOND.createBlockData()));
    }

    private void world(Player player) {
        World world = player.getWorld();
        say(
                "world sea="
                        + world.getSeaLevel()
                        + " logical="
                        + world.getLogicalHeight()
                        + " min="
                        + world.getMinHeight()
                        + " max="
                        + world.getMaxHeight());
        Location spawn = world.getSpawnLocation();
        List<String> heights = new ArrayList<>();
        int[][] columns = {{0, 0}, {16, 16}, {-40, 50}, {100, -100}, {7, 300}};
        for (int[] column : columns) {
            StringBuilder one = new StringBuilder();
            for (HeightMap map :
                    List.of(
                            HeightMap.MOTION_BLOCKING,
                            HeightMap.MOTION_BLOCKING_NO_LEAVES,
                            HeightMap.OCEAN_FLOOR,
                            HeightMap.WORLD_SURFACE)) {
                one.append(world.getHighestBlockYAt(column[0], column[1], map)).append('/');
            }
            heights.add(
                    column[0]
                            + ","
                            + column[1]
                            + "="
                            + one
                            + world.getHighestBlockYAt(column[0], column[1]));
        }
        say("world heights " + heights);
        say(
                "world spawn="
                        + spawn.getBlockX()
                        + ","
                        + spawn.getBlockY()
                        + ","
                        + spawn.getBlockZ()
                        + " top="
                        + world.getHighestBlockAt(spawn).getType()
                        + " generated="
                        + world.isChunkGenerated(0, 0)
                        + " far="
                        + world.isChunkGenerated(10_000, 10_000));
    }

    private void reads(Player player) {
        World world = player.getWorld();
        Location spawn = world.getSpawnLocation();
        int x = spawn.getBlockX();
        int z = spawn.getBlockZ();
        int top = world.getHighestBlockYAt(x, z);
        Block ground = world.getBlockAt(x, top, z);
        StringBuilder column = new StringBuilder();
        for (int dy = -3; dy <= 2; dy++) {
            column.append(world.getBlockAt(x, top + dy, z).getType()).append(' ');
        }
        say("read column " + column.toString().trim());
        say(
                "read ground type="
                        + ground.getType()
                        + " empty="
                        + ground.isEmpty()
                        + " liquid="
                        + ground.isLiquid()
                        + " passable="
                        + ground.isPassable()
                        + " above="
                        + ground.getRelative(BlockFace.UP).getType()
                        + " data="
                        + ground.getBlockData().getAsString()
                        + "/"
                        + ground.getBlockData().getAsString(true)
                        + " face="
                        + ground.getFace(ground.getRelative(BlockFace.NORTH)));
        say(
                "read same="
                        + world.getBlockAt(new Location(world, x + 0.9, top + 0.2, z + 0.1))
                                .equals(ground)
                        + " loc="
                        + (ground.getLocation().getBlockY() == top)
                        + " state="
                        + ground.getState().getType());
    }

    private void writes(Player player) {
        World world = player.getWorld();
        Location spawn = world.getSpawnLocation();
        int x = spawn.getBlockX();
        int z = spawn.getBlockZ();
        Block block = world.getBlockAt(x, Y, z);
        block.setType(Material.STONE);
        say("write stone=" + block.getType());
        block.setBlockData(Bukkit.createBlockData("minecraft:oak_log[axis=z]"));
        say("write log=" + block.getBlockData().getAsString());
        block.setType(Material.CHEST);
        say("write chest=" + block.getType() + " state=" + block.getState().getType());
        block.setType(Material.STONE, false);
        say("write over chest=" + block.getType() + " state=" + block.getState().getType());
        var state = block.getState();
        state.setType(Material.DIRT);
        block.setType(Material.GLASS);
        say("write update soft=" + state.update() + " now=" + block.getType());
        say("write update force=" + state.update(true) + " now=" + block.getType());
        say("write highest=" + world.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING));
        block.setType(Material.AIR);
        say(
                "write cleared="
                        + block.getType()
                        + " highest="
                        + (world.getHighestBlockYAt(x, z) < Y)
                        + " bad="
                        + safe(() -> {
                            world.getBlockAt(x, Y, z).setType(Material.DIAMOND);
                            return "no error";
                        }));
    }

    private void border() {
        World world = Bukkit.getWorlds().get(0);
        var border = world.getWorldBorder();
        double size = border.getSize();
        border.setSize(1000);
        border.setCenter(10, -10);
        border.setDamageBuffer(3);
        border.setDamageAmount(0.5);
        border.setWarningDistance(9);
        border.setWarningTime(30);
        say(
                "border size="
                        + border.getSize()
                        + " center="
                        + border.getCenter().getX()
                        + ","
                        + border.getCenter().getZ()
                        + " buffer="
                        + border.getDamageBuffer()
                        + " amount="
                        + border.getDamageAmount()
                        + " warn="
                        + border.getWarningDistance()
                        + "/"
                        + border.getWarningTime()
                        + " inside="
                        + border.isInside(new Location(world, 400, 70, 0))
                        + "/"
                        + border.isInside(new Location(world, 600, 70, 0)));
        border.setSize(0.1);
        say("border min=" + border.getSize() + " max=" + border.getMaxSize());
        border.reset();
        say("border reset=" + border.getSize() + " same=" + (size == border.getSize()));
    }

    private void spawns(Player player) {
        World world = player.getWorld();
        Location spawn = world.getSpawnLocation();
        Location above = new Location(world, spawn.getBlockX() + 3.5, Y, spawn.getBlockZ() + 3.5);
        var zombie = world.spawnEntity(above, EntityType.ZOMBIE);
        say(
                "spawn zombie="
                        + zombie.getType()
                        + " living="
                        + (zombie instanceof LivingEntity)
                        + " alive="
                        + zombie.isValid());
        zombie.remove();
        var bolt = world.strikeLightningEffect(above);
        say("spawn bolt=" + bolt.getType() + " effect=" + bolt.isEffect());
        bolt.remove();
        say("spawn explosion=" + world.createExplosion(above, 0f, false, false));
        world.setWeatherDuration(2000);
        world.setThunderDuration(3000);
        say("spawn durations=" + world.getWeatherDuration() + "/" + world.getThunderDuration());
    }

    private void basics(Player player) {
        player.setWalkSpeed(0.35f);
        player.setFlySpeed(0.25f);
        player.setLevel(11);
        player.setExp(0.5f);
        player.setFireTicks(50);
        player.setFreezeTicks(40);
        player.setFallDistance(2.5f);
        player.setRemainingAir(120);
        say(
                "player speeds="
                        + player.getWalkSpeed()
                        + "/"
                        + player.getFlySpeed()
                        + " exp="
                        + player.getLevel()
                        + "/"
                        + player.getExp()
                        + " fire="
                        + player.getFireTicks()
                        + " freeze="
                        + player.getFreezeTicks()
                        + "/"
                        + player.getMaxFreezeTicks()
                        + " fall="
                        + player.getFallDistance()
                        + " air="
                        + player.getRemainingAir()
                        + "/"
                        + player.getMaximumAir());
        player.setFireTicks(0);
        player.setFreezeTicks(0);
        player.addPotionEffect(new PotionEffect(PotionEffectType.SPEED, 600, 1));
        player.addPotionEffect(new PotionEffect(PotionEffectType.NIGHT_VISION, 1200, 0));
        List<String> effects = new ArrayList<>();
        for (PotionEffect effect : player.getActivePotionEffects()) {
            effects.add(
                    effect.getType().getKey()
                            + "@"
                            + effect.getAmplifier()
                            + "/"
                            + effect.hasParticles());
        }
        java.util.Collections.sort(effects);
        say("player effects=" + effects + " has=" + player.hasPotionEffect(PotionEffectType.SPEED));
        player.removePotionEffect(PotionEffectType.SPEED);
        player.removePotionEffect(PotionEffectType.NIGHT_VISION);
        player.getEquipment().setHelmet(new ItemStack(Material.DIAMOND_HELMET));
        player.getEquipment().setItemInMainHand(new ItemStack(Material.STICK, 3));
        say(
                "player equipment helmet="
                        + player.getEquipment().getHelmet()
                        + " hand="
                        + player.getEquipment().getItemInMainHand()
                        + " chest="
                        + player.getEquipment().getChestplate()
                        + " item="
                        + player.getEquipment().getItem(EquipmentSlot.HEAD).getType()
                        + " holder="
                        + (player.getEquipment().getHolder() == player));
        player.getEquipment().clear();
        say(
                "player eyes="
                        + (player.getEyeLocation().getY() - player.getLocation().getY())
                        + " sneaking="
                        + player.isSneaking()
                        + " locale="
                        + player.getLocale()
                        + " address="
                        + (player.getAddress() != null)
                        + " canSee="
                        + player.canSee(player));
        player.sendTitle("Hi", "there", 5, 20, 5);
        player.resetTitle();
        player.playSound(player.getLocation(), org.bukkit.Sound.ENTITY_PLAYER_LEVELUP, 1f, 1f);
        player.stopSound("minecraft:entity.player.levelup");
        player.setPlayerListHeaderFooter("head", "foot");
        player.setPlayerListName("Botty");
        String listName = player.getPlayerListName();
        player.setPlayerListName(null);
        player.setPlayerTime(6000, false);
        long fixed = player.getPlayerTime() % 24000;
        boolean relative = player.isPlayerTimeRelative();
        player.resetPlayerTime();
        player.setPlayerWeather(org.bukkit.WeatherType.DOWNFALL);
        var weather = player.getPlayerWeather();
        player.resetPlayerWeather();
        say(
                "player presentation list="
                        + listName
                        + "/"
                        + player.getPlayerListName()
                        + " time="
                        + fixed
                        + "/"
                        + relative
                        + "/"
                        + player.isPlayerTimeRelative()
                        + " weather="
                        + weather
                        + "/"
                        + player.getPlayerWeather());
        player.setWalkSpeed(0.2f);
        player.setFlySpeed(0.1f);
        player.setLevel(0);
        player.setExp(0f);
        say("player stat=" + player.getStatistic(org.bukkit.Statistic.LEAVE_GAME));
    }
}
