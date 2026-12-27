// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.blockstatedrive;

import java.util.List;
import java.util.StringJoiner;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.Barrel;
import org.bukkit.block.Bed;
import org.bukkit.block.BlastFurnace;
import org.bukkit.block.Block;
import org.bukkit.block.BlockState;
import org.bukkit.block.BrewingStand;
import org.bukkit.block.Chest;
import org.bukkit.block.Container;
import org.bukkit.block.Crafter;
import org.bukkit.block.Dispenser;
import org.bukkit.block.Dropper;
import org.bukkit.block.Furnace;
import org.bukkit.block.Hopper;
import org.bukkit.block.ShulkerBox;
import org.bukkit.block.Smoker;
import org.bukkit.block.TileState;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.inventory.BrewerInventory;
import org.bukkit.inventory.FurnaceInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.bukkit.loot.Lootable;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Prints what the block states of ADR-063 answer, for the differential with Paper. Each line is one
 * observation; {@code bs run} does everything on the server thread on one block.
 */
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
