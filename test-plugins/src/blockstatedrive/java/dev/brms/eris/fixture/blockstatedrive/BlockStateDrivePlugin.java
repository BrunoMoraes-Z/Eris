// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.blockstatedrive;

import com.destroystokyo.paper.profile.PlayerProfile;
import java.util.List;
import java.util.StringJoiner;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.SkullType;
import org.bukkit.block.Banner;
import org.bukkit.block.Barrel;
import org.bukkit.block.Bed;
import org.bukkit.block.BlastFurnace;
import org.bukkit.block.Block;
import org.bukkit.block.BlockFace;
import org.bukkit.block.BlockState;
import org.bukkit.block.BrewingStand;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.Crafter;
import org.bukkit.block.CreatureSpawner;
import org.bukkit.block.Dispenser;
import org.bukkit.block.Dropper;
import org.bukkit.block.Furnace;
import org.bukkit.block.Hopper;
import org.bukkit.block.ShulkerBox;
import org.bukkit.block.Sign;
import org.bukkit.block.Skull;
import org.bukkit.block.Smoker;
import org.bukkit.block.TileState;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.block.sign.Side;
import org.bukkit.block.sign.SignSide;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.EntityType;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.ShieldMeta;
import org.bukkit.loot.Lootable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Prints what the block states of ADR-063 answer, for the differential with Paper. Each line is one
 * observation; {@code bs run} does everything on the server thread on one block.
 */
@SuppressWarnings({"deprecation", "removal"}) // the calls plugins still make
public final class BlockStateDrivePlugin extends JavaPlugin {

    private static final List<Material> TYPES =
            List.of(
                    Material.BARREL,
                    Material.SHULKER_BOX,
                    Material.LIGHT_BLUE_SHULKER_BOX,
                    Material.DISPENSER,
                    Material.DROPPER,
                    Material.CRAFTER,
                    Material.FURNACE,
                    Material.BLAST_FURNACE,
                    Material.SMOKER,
                    Material.BREWING_STAND,
                    Material.CHEST,
                    Material.HOPPER,
                    Material.SPAWNER,
                    Material.BEACON,
                    Material.JUKEBOX,
                    Material.LECTERN,
                    Material.LIGHT_BLUE_BED,
                    Material.STONE);

    @Override
    public void onEnable() {
        getLogger().info("bs: enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        if (args[0].equals("typed")) {
            typed();
            return true;
        }
        if (!args[0].equals("run")) {
            at(args);
            return true;
        }
        Block block = getServer().getWorlds().get(0).getBlockAt(900, 100, 900);
        for (Material type : TYPES) {
            guarded("types " + type, () -> types(fresh(block, type)));
        }
        guarded("snapshot", () -> snapshot(fresh(block, Material.BARREL)));
        guarded("chest", () -> chest(fresh(block, Material.CHEST)));
        guarded("furnace", () -> furnace(fresh(block, Material.FURNACE)));
        guarded("brewer", () -> brewer(fresh(block, Material.BREWING_STAND)));
        for (Material type :
                List.of(Material.BARREL, Material.FURNACE, Material.SPAWNER, Material.BEACON)) {
            guarded("data " + type, () -> data(fresh(block, type)));
        }
        guarded("replaced", () -> replaced(fresh(block, Material.BARREL)));
        for (Material type : List.of(Material.BARREL, Material.CHEST, Material.FURNACE)) {
            guarded("restore " + type, () -> restore(fresh(block, type)));
            guarded("live " + type, () -> live(fresh(block, type)));
        }
        for (String how : List.of("recolour", "recolouredit", "recolourlive")) {
            guarded(how, () -> recoloured(fresh(block, Material.RED_SHULKER_BOX), how));
        }
        guarded("recolour over", () -> recolouredOver(fresh(block, Material.RED_SHULKER_BOX)));
        fresh(block, Material.AIR);
        getLogger().info("bs: done");
        return true;
    }

    /**
     * {@code bs <op> x y z}: one operation on a block a GameTest set up, which checks the game's
     * own block entity afterwards.
     */
    private void at(String[] args) {
        Block block =
                getServer()
                        .getWorlds()
                        .get(0)
                        .getBlockAt(
                                Integer.parseInt(args[1]),
                                Integer.parseInt(args[2]),
                                Integer.parseInt(args[3]));
        BlockState state = block.getState();
        switch (args[0]) {
            // Looks at the snapshot and writes the state back unchanged.
            case "touch" -> {
                if (state instanceof Container container) {
                    container.getSnapshotInventory().getContents();
                }
                state.update();
            }
            // Puts a stack as large as the snapshot in slot 1 of it.
            case "size" -> {
                Inventory snapshot = ((Container) state).getSnapshotInventory();
                snapshot.setItem(1, new ItemStack(Material.STICK, snapshot.getSize()));
                state.update();
            }
            case "move" -> {
                Inventory snapshot = ((Container) state).getSnapshotInventory();
                snapshot.setItem(2, snapshot.getItem(0));
                snapshot.setItem(0, null);
                state.update();
            }
            case "restore" -> {
                block.setType(Material.AIR, false);
                state.update(true, false);
            }
            case "recolour", "recolourlive", "recolouredit" -> recolour(block, args[0]);
            default -> throw new IllegalArgumentException(args[0]);
        }
    }

    /** {@code setType} to another colour and {@code update(true)}, with three kinds of state. */
    private static void recolour(Block block, String how) {
        BlockState state = block.getState(!how.equals("recolourlive"));
        if (how.equals("recolouredit")) {
            ((Container) state).getSnapshotInventory().setItem(5, new ItemStack(Material.STICK, 3));
        }
        state.setType(Material.BLUE_SHULKER_BOX);
        state.update(true, false);
    }

    private interface Step {
        String run();
    }

    private void guarded(String label, Step step) {
        String result;
        try {
            result = step.run();
        } catch (RuntimeException e) {
            result = "threw " + e.getClass().getSimpleName() + " " + e.getMessage();
        }
        getLogger().info("bs: " + label + " = " + result);
    }

    // --- spawners, skulls, banners and signs ---------------------------------------------------

    private void typed() {
        Block block = getServer().getWorlds().get(0).getBlockAt(900, 100, 900);
        guarded("spawner", () -> spawner(fresh(block, Material.SPAWNER)));
        guarded("spawner live", () -> spawnerLive(fresh(block, Material.SPAWNER)));
        guarded("sign", () -> sign(fresh(block, Material.OAK_SIGN)));
        guarded("sign waxed", () -> waxed(fresh(block, Material.OAK_HANGING_SIGN)));
        guarded("skull", () -> skull(fresh(block, Material.PLAYER_HEAD)));
        guarded("wither skull", () -> otherSkull(fresh(block, Material.WITHER_SKELETON_SKULL)));
        guarded("banner", () -> banner(fresh(block, Material.RED_BANNER)));
        guarded("item spawner", () -> itemSpawner(block));
        guarded("item sign", () -> itemSign(block));
        guarded("item shield", () -> itemShield(block));
        guarded("item placed spawner", () -> placedSpawnerItem(block));
        guarded("item placed sign", () -> placedSignItem(block));
        // Off the server thread a sign has no block entity to give.
        Block sign = fresh(block, Material.OAK_SIGN);
        getServer()
                .getScheduler()
                .runTaskAsynchronously(
                        this,
                        () -> {
                            guarded(
                                    "sign async",
                                    () ->
                                            "snapshot="
                                                    + asyncFailure(() -> sign.getState())
                                                    + " live="
                                                    + asyncFailure(() -> sign.getState(false)));
                            getLogger().info("bs: typed done");
                        });
    }

    // The class and the start of the message: Paper goes on to describe its own block.
    private static String asyncFailure(Runnable run) {
        String failure = failure(run);
        int end = failure.indexOf('?');
        return end < 0 ? failure : failure.substring(0, end);
    }

    private static String spawnerText(CreatureSpawner s) {
        return s.getSpawnedType()
                + "/"
                + s.getCreatureTypeName()
                + " delay="
                + s.getDelay()
                + " min="
                + s.getMinSpawnDelay()
                + " max="
                + s.getMaxSpawnDelay()
                + " count="
                + s.getSpawnCount()
                + " near="
                + s.getMaxNearbyEntities()
                + " player="
                + s.getRequiredPlayerRange()
                + " range="
                + s.getSpawnRange();
    }

    private static String failure(Runnable run) {
        try {
            run.run();
            return "ok";
        } catch (RuntimeException e) {
            // The quiet log check reads "Exception" in any line as a failure.
            return e.getClass().getSimpleName().replace("Exception", "Error")
                    + " "
                    + e.getMessage();
        }
    }

    private static String spawner(Block block) {
        CreatureSpawner state = (CreatureSpawner) block.getState();
        String fresh = spawnerText(state);
        CreatureSpawner stale = (CreatureSpawner) block.getState();
        state.setSpawnedType(EntityType.ZOMBIE);
        state.setMinSpawnDelay(40);
        state.setMaxSpawnDelay(90);
        state.setDelay(55);
        state.setSpawnCount(2);
        state.setMaxNearbyEntities(3);
        state.setRequiredPlayerRange(1);
        state.setSpawnRange(5);
        String before = spawnerText((CreatureSpawner) block.getState());
        boolean updated = state.update();
        String after = spawnerText((CreatureSpawner) block.getState());
        CreatureSpawner copy = (CreatureSpawner) state.copy();
        copy.setSpawnedType(EntityType.COW);
        String copied = spawnerText(copy) + " original=" + state.getSpawnedType();
        // The snapshot taken before wins when it is written last.
        stale.update();
        String reverted = spawnerText((CreatureSpawner) block.getState());
        state.update();
        CreatureSpawner empty = (CreatureSpawner) block.getState();
        empty.setSpawnedType(null);
        empty.update();
        CreatureSpawner named = (CreatureSpawner) block.getState();
        String cleared = spawnerText(named);
        named.setCreatureTypeByName("Skeleton");
        return "fresh="
                + fresh
                + " unwritten="
                + before
                + " updated="
                + updated
                + " after="
                + after
                + " copy="
                + copied
                + " stale="
                + reverted
                + " cleared="
                + cleared
                + " named="
                + named.getSpawnedType()
                + " min="
                + failure(() -> named.setMinSpawnDelay(1000))
                + " max="
                + failure(() -> named.setMaxSpawnDelay(0))
                + " unknown="
                + failure(() -> named.setSpawnedType(EntityType.UNKNOWN));
    }

    private static String spawnerLive(Block block) {
        CreatureSpawner live = (CreatureSpawner) block.getState(false);
        live.setSpawnedType(EntityType.PIG);
        live.setDelay(77);
        CreatureSpawner read = (CreatureSpawner) block.getState();
        return read.getSpawnedType() + " " + read.getDelay() + " snapshot=" + live.isSnapshot();
    }

    private static String side(SignSide side) {
        // Consoles differ in how they print the section sign.
        return String.join("|", side.getLines()).replace('\u00a7', '&')
                + " color="
                + side.getColor()
                + " glow="
                + side.isGlowingText();
    }

    private static String sign(Block block) {
        Sign state = (Sign) block.getState();
        String fresh = side(state.getSide(Side.FRONT)) + " waxed=" + state.isWaxed();
        state.setLine(0, "\u00a7cred");
        state.line(1, Component.text("plain"));
        state.setLine(2, null);
        state.setColor(DyeColor.LIGHT_BLUE);
        state.setGlowingText(true);
        state.getSide(Side.BACK).setLine(3, "back");
        state.getSide(Side.BACK).setColor(DyeColor.LIME);
        state.lines().set(2, Component.text("set"));
        boolean updated = state.update();
        Sign read = (Sign) block.getState();
        return "fresh="
                + fresh
                + " updated="
                + updated
                + " front="
                + side(read.getSide(Side.FRONT))
                + " back="
                + side(read.getSide(Side.BACK))
                + " null="
                + failure(() -> read.line(0, null))
                + " range="
                + failure(() -> read.setLine(4, "x")).split(" ")[0];
    }

    private static String waxed(Block block) {
        Sign state = (Sign) block.getState();
        state.setWaxed(true);
        state.setLine(0, "first");
        state.update();
        Sign second = (Sign) block.getState();
        boolean was = second.isWaxed();
        second.setLine(0, "second");
        second.update();
        Sign third = (Sign) block.getState();
        third.setEditable(true);
        third.update();
        Sign last = (Sign) block.getState();
        return was + " " + second.getLine(0) + " " + last.getLine(0) + " " + last.isWaxed();
    }

    private static String skullText(Skull skull) {
        return skull.hasOwner()
                + " "
                + skull.getOwner()
                + " "
                + (skull.getOwnerProfile() == null ? null : skull.getOwnerProfile().getUniqueId())
                + " "
                + skull.getSkullType()
                + " "
                + skull.getRotation()
                + " "
                + skull.getNoteBlockSound();
    }

    private String skull(Block block) {
        Skull state = (Skull) block.getState();
        String fresh = skullText(state);
        PlayerProfile profile = getServer().createProfile(new UUID(1L, 2L), "eris");
        state.setOwnerProfile(profile);
        state.setNoteBlockSound(NamespacedKey.minecraft("entity.pig.ambient"));
        state.setRotation(BlockFace.EAST);
        boolean updated = state.update();
        Skull read = (Skull) block.getState();
        String after = skullText(read);
        read.setOwnerProfile(null);
        read.setNoteBlockSound(null);
        String unwritten = skullText(read);
        read.update();
        return "fresh="
                + fresh
                + " updated="
                + updated
                + " after="
                + after
                + " unwritten="
                + unwritten
                + " cleared="
                + skullText((Skull) block.getState())
                + " long="
                + state.setOwner("a_name_of_more_than_16")
                + " type="
                + failure(() -> state.setSkullType(SkullType.ZOMBIE))
                + " null="
                + failure(() -> state.setOwningPlayer(null)).split(" ")[0];
    }

    private String otherSkull(Block block) {
        Skull state = (Skull) block.getState();
        state.setOwnerProfile(getServer().createProfile(new UUID(1L, 2L), "eris"));
        state.update();
        return skullText((Skull) block.getState());
    }

    private static String bannerText(Banner banner) {
        StringJoiner patterns = new StringJoiner(",");
        for (Pattern pattern : banner.getPatterns()) {
            patterns.add(pattern.getColor() + ":" + pattern.getPattern().getKey());
        }
        return banner.getBaseColor() + " " + banner.numberOfPatterns() + " [" + patterns + "]";
    }

    private static String banner(Block block) {
        Banner state = (Banner) block.getState();
        String fresh = bannerText(state);
        state.addPattern(new Pattern(DyeColor.BLUE, PatternType.STRIPE_TOP));
        state.addPattern(new Pattern(DyeColor.WHITE, PatternType.CROSS));
        state.addPattern(new Pattern(DyeColor.BLACK, PatternType.BORDER));
        state.setPattern(1, new Pattern(DyeColor.GREEN, PatternType.RHOMBUS));
        state.removePattern(0);
        state.setBaseColor(DyeColor.YELLOW);
        String unwritten = bannerText(state);
        boolean updated = state.update();
        Banner read = (Banner) block.getState();
        String after = bannerText(read) + " block=" + block.getType();
        read.setPatterns(List.of());
        read.update();
        return "fresh="
                + fresh
                + " unwritten="
                + unwritten
                + " updated="
                + updated
                + " after="
                + after
                + " emptied="
                + bannerText((Banner) block.getState());
    }

    private String itemSpawner(Block block) {
        ItemStack item = new ItemStack(Material.SPAWNER);
        BlockStateMeta meta = (BlockStateMeta) item.getItemMeta();
        String before =
                meta.hasBlockState() + " " + spawnerText((CreatureSpawner) meta.getBlockState());
        CreatureSpawner state = (CreatureSpawner) meta.getBlockState();
        state.setSpawnedType(EntityType.BLAZE);
        state.setDelay(33);
        String unchanged =
                String.valueOf(((CreatureSpawner) meta.getBlockState()).getSpawnedType());
        meta.setBlockState(state);
        item.setItemMeta(meta);
        BlockStateMeta read = (BlockStateMeta) item.getItemMeta();
        CreatureSpawner got = (CreatureSpawner) read.getBlockState();
        // The item's data reaches a placed block as the plugin copies it.
        Block placed = fresh(block, Material.SPAWNER);
        CreatureSpawner target = (CreatureSpawner) placed.getState();
        target.setSpawnedType(got.getSpawnedType());
        target.setDelay(got.getDelay());
        target.update();
        store(block, 0, item);
        return before
                + " unchanged="
                + unchanged
                + " has="
                + read.hasBlockState()
                + " got="
                + spawnerText(got)
                + " placed="
                + got.isPlaced()
                + " x="
                + got.getX()
                + " block="
                + failure(got::getBlock).split(" ")[0]
                + " update="
                + got.update()
                + " world="
                + spawnerText((CreatureSpawner) placed.getState())
                + " wrong="
                + failure(() -> read.setBlockState((Sign) signState())).split(" ")[0];
    }

    private static BlockState signState() {
        return ((BlockStateMeta) new ItemStack(Material.OAK_SIGN).getItemMeta()).getBlockState();
    }

    private static Inventory chestBeside(Block block) {
        Block chest = block.getRelative(2, 0, 0);
        if (chest.getType() != Material.CHEST) {
            chest.setType(Material.CHEST, false);
        }
        return ((Chest) chest.getState()).getInventory();
    }

    private static void store(Block block, int slot, ItemStack item) {
        chestBeside(block).setItem(slot, item);
    }

    private static String placedSpawnerItem(Block block) {
        CreatureSpawner placed = (CreatureSpawner) fresh(block, Material.SPAWNER).getState();
        placed.setSpawnedType(EntityType.PIG);
        NamespacedKey key = new NamespacedKey("test", "a");
        placed.getPersistentDataContainer().set(key, PersistentDataType.STRING, "b");
        ItemStack item = new ItemStack(Material.SPAWNER);
        BlockStateMeta meta = (BlockStateMeta) item.getItemMeta();
        meta.setBlockState(placed);
        item.setItemMeta(meta);
        store(block, 3, item);
        CreatureSpawner read =
                (CreatureSpawner) ((BlockStateMeta) item.getItemMeta()).getBlockState();
        return read.getSpawnedType()
                + " data="
                + read.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private static String placedSignItem(Block block) {
        Sign placed = (Sign) fresh(block, Material.OAK_SIGN).getState();
        placed.setLine(1, "placed");
        NamespacedKey key = new NamespacedKey("test", "a");
        placed.getPersistentDataContainer().set(key, PersistentDataType.STRING, "b");
        ItemStack item = new ItemStack(Material.OAK_SIGN);
        BlockStateMeta meta = (BlockStateMeta) item.getItemMeta();
        meta.setBlockState(placed);
        item.setItemMeta(meta);
        store(block, 4, item);
        Sign read = (Sign) ((BlockStateMeta) item.getItemMeta()).getBlockState();
        return read.getLine(1)
                + " data="
                + read.getPersistentDataContainer().get(key, PersistentDataType.STRING);
    }

    private static String itemSign(Block block) {
        ItemStack item = new ItemStack(Material.OAK_SIGN);
        BlockStateMeta meta = (BlockStateMeta) item.getItemMeta();
        Sign state = (Sign) meta.getBlockState();
        String fresh = side(state.getSide(Side.FRONT));
        state.setLine(0, "kept");
        state.getPersistentDataContainer()
                .set(new NamespacedKey("test", "a"), PersistentDataType.STRING, "b");
        meta.setBlockState(state);
        item.setItemMeta(meta);
        store(block, 1, item);
        Sign read = (Sign) ((BlockStateMeta) item.getItemMeta()).getBlockState();
        return fresh
                + " read="
                + read.getLine(0)
                + " data="
                + read.getPersistentDataContainer()
                        .get(new NamespacedKey("test", "a"), PersistentDataType.STRING);
    }

    private static String itemShield(Block block) {
        ItemStack item = new ItemStack(Material.SHIELD);
        BlockStateMeta meta = (BlockStateMeta) item.getItemMeta();
        Banner state = (Banner) meta.getBlockState();
        String fresh = meta.hasBlockState() + " " + bannerText(state);
        state.setBaseColor(DyeColor.PURPLE);
        state.addPattern(new Pattern(DyeColor.ORANGE, PatternType.CREEPER));
        meta.setBlockState(state);
        item.setItemMeta(meta);
        store(block, 2, item);
        BlockStateMeta read = (BlockStateMeta) item.getItemMeta();
        return fresh
                + " has="
                + read.hasBlockState()
                + " state="
                + bannerText((Banner) read.getBlockState())
                + " patterns="
                + ((BannerMeta) read).numberOfPatterns()
                + " base="
                + ((ShieldMeta) read).getBaseColor();
    }

    private static Block fresh(Block block, Material type) {
        // Through air, so the block entity is a new one.
        block.setType(Material.AIR, false);
        block.setType(type, false);
        return block;
    }

    private static String types(Block block) {
        BlockState state = block.getState();
        StringJoiner found = new StringJoiner(",");
        List<Class<?>> types =
                List.of(
                        TileState.class,
                        Container.class,
                        InventoryHolder.class,
                        Lootable.class,
                        Barrel.class,
                        ShulkerBox.class,
                        Dispenser.class,
                        Dropper.class,
                        Crafter.class,
                        Furnace.class,
                        BlastFurnace.class,
                        Smoker.class,
                        BrewingStand.class,
                        Chest.class,
                        Hopper.class,
                        Bed.class);
        for (Class<?> type : types) {
            // Paper's jukebox, lectern and others hold inventories Eris does not type yet.
            boolean untyped =
                    block.getType() == Material.JUKEBOX
                            || block.getType() == Material.LECTERN
                            || block.getType() == Material.BEACON;
            if (type.isInstance(state) && !(untyped && type == InventoryHolder.class)) {
                found.add(type.getSimpleName());
            }
        }
        String text = found.toString();
        if (state instanceof ShulkerBox box) {
            text += " colour=" + box.getColor();
        }
        if (state instanceof Bed bed) {
            text += " colour=" + bed.getColor();
        }
        if (state instanceof Container container) {
            Inventory inventory = container.getInventory();
            Inventory snapshot = container.getSnapshotInventory();
            text +=
                    " live="
                            + inventory.getType()
                            + "/"
                            + inventory.getSize()
                            + " snapshot="
                            + snapshot.getType()
                            + "/"
                            + snapshot.getSize()
                            + " furnace="
                            + (inventory instanceof FurnaceInventory)
                            + " brewer="
                            + (inventory instanceof BrewerInventory)
                            + " holderState="
                            + (inventory.getHolder() instanceof Container);
        }
        return text;
    }

    private static String snapshot(Block block) {
        Barrel state = (Barrel) block.getState();
        state.getInventory().setItem(0, new ItemStack(Material.DIAMOND, 8));
        Barrel taken = (Barrel) block.getState();
        taken.getSnapshotInventory().setItem(1, new ItemStack(Material.EMERALD, 2));
        Barrel copy = (Barrel) taken.copy();
        copy.getSnapshotInventory().setItem(2, new ItemStack(Material.STICK, 3));
        String before = contents(((Barrel) block.getState()).getInventory());
        boolean updated = taken.update();
        String after = contents(((Barrel) block.getState()).getInventory());
        boolean copied = copy.update();
        return "before="
                + before
                + " updated="
                + updated
                + " after="
                + after
                + " copied="
                + copied
                + " afterCopy="
                + contents(((Barrel) block.getState()).getInventory());
    }

    private static String chest(Block block) {
        ((Chest) block.getState()).getInventory().setItem(3, new ItemStack(Material.DIAMOND, 4));
        Chest state = (Chest) block.getState();
        state.getSnapshotInventory().setItem(3, null);
        String untouched = contents(state.getBlockInventory());
        boolean updated = state.update();
        return "untouched="
                + untouched
                + " updated="
                + updated
                + " after="
                + contents(((Chest) block.getState()).getInventory());
    }

    private static String furnace(Block block) {
        FurnaceInventory inventory = ((Furnace) block.getState()).getInventory();
        inventory.setSmelting(new ItemStack(Material.DIAMOND, 1));
        inventory.setResult(new ItemStack(Material.EMERALD, 2));
        Furnace state = (Furnace) block.getState();
        state.getSnapshotInventory().setResult(new ItemStack(Material.STICK, 5));
        state.update();
        return contents(((Furnace) block.getState()).getInventory());
    }

    private static String brewer(Block block) {
        BrewerInventory inventory = ((BrewingStand) block.getState()).getInventory();
        inventory.setIngredient(new ItemStack(Material.DIAMOND, 1));
        BrewingStand state = (BrewingStand) block.getState();
        state.getSnapshotInventory().setIngredient(new ItemStack(Material.EMERALD, 1));
        state.update();
        return contents(((BrewingStand) block.getState()).getInventory());
    }

    private String data(Block block) {
        NamespacedKey key = new NamespacedKey(this, "owner");
        TileState state = (TileState) block.getState();
        state.getPersistentDataContainer().set(key, PersistentDataType.STRING, "alice");
        String unwritten = read(block, key);
        boolean updated = state.update();
        return "unwritten=" + unwritten + " updated=" + updated + " read=" + read(block, key);
    }

    private static String read(Block block, NamespacedKey key) {
        return ((TileState) block.getState())
                .getPersistentDataContainer()
                .get(key, PersistentDataType.STRING);
    }

    private static String replaced(Block block) {
        Barrel state = (Barrel) block.getState();
        state.getSnapshotInventory().setItem(0, new ItemStack(Material.DIAMOND, 1));
        block.setType(Material.FURNACE, false);
        return "updated="
                + state.update()
                + " other="
                + contents(((Furnace) block.getState()).getInventory());
    }

    private static String restore(Block block) {
        ((Container) block.getState())
                .getInventory()
                .setItem(0, new ItemStack(Material.DIAMOND, 8));
        Container state = (Container) block.getState();
        block.setType(Material.AIR, false);
        String kept = contents(state.getSnapshotInventory());
        boolean updated = state.update(true, false);
        return "kept="
                + kept
                + " updated="
                + updated
                + " after="
                + contents(((Container) block.getState()).getInventory());
    }

    private static String live(Block block) {
        Container state = (Container) block.getState(false);
        state.getSnapshotInventory().setItem(0, new ItemStack(Material.DIAMOND, 2));
        return contents(((Container) block.getState()).getInventory());
    }

    private static String recoloured(Block block, String how) {
        ((Container) block.getState())
                .getInventory()
                .setItem(0, new ItemStack(Material.DIAMOND, 8));
        recolour(block, how);
        return block.getType() + " " + contents(((Container) block.getState()).getInventory());
    }

    /** A state of a red box written over a blue one that holds something else. */
    private static String recolouredOver(Block block) {
        ((Container) block.getState())
                .getInventory()
                .setItem(0, new ItemStack(Material.DIAMOND, 8));
        BlockState red = block.getState();
        fresh(block, Material.BLUE_SHULKER_BOX);
        ((Container) block.getState()).getInventory().setItem(1, new ItemStack(Material.STICK, 2));
        boolean updated = red.update(true, false);
        return updated
                + " "
                + block.getType()
                + " "
                + contents(((Container) block.getState()).getInventory());
    }

    private static String contents(Inventory inventory) {
        StringJoiner text = new StringJoiner(",", "[", "]");
        for (int i = 0; i < inventory.getSize(); i++) {
            ItemStack stack = inventory.getItem(i);
            if (stack != null && !stack.getType().isAir()) {
                text.add(i + ":" + stack.getType() + "x" + stack.getAmount());
            }
        }
        return text.toString();
    }
}
