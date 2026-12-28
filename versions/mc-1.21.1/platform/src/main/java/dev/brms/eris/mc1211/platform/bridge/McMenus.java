// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.Optional;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.SimpleMenuProvider;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.level.Level;

/**
 * Builds the vanilla menu for a plain container, the way {@code CraftHumanEntity#openInventory}.
 */
final class McMenus {

    private McMenus() {}

    /** A chest-like menu type for a number of rows, 1 to 6. */
    static MenuType<ChestMenu> chestType(int rows) {
        return switch (rows) {
            case 1 -> MenuType.GENERIC_9x1;
            case 2 -> MenuType.GENERIC_9x2;
            case 3 -> MenuType.GENERIC_9x3;
            case 4 -> MenuType.GENERIC_9x4;
            case 5 -> MenuType.GENERIC_9x5;
            case 6 -> MenuType.GENERIC_9x6;
            default -> throw new IllegalArgumentException("rows " + rows);
        };
    }

    /** The menu key a container of this size gets, as Paper picks it. */
    static String keyForSize(int size) {
        return switch (size) {
            case 5 -> "minecraft:hopper";
            case 9 -> "minecraft:generic_9x1";
            default -> size % 9 == 0 && size <= 54 ? "minecraft:generic_9x" + size / 9 : null;
        };
    }

    /** A provider that opens {@code container}, or null when no vanilla menu fits its type. */
    static MenuProvider provider(Container container, String menuTypeKey, Component title) {
        if (container instanceof net.minecraft.world.entity.player.Inventory owner) {
            return new SimpleMenuProvider(
                    (id, inventory, player) -> new PlayerInventoryMenu(id, inventory, owner),
                    title);
        }
        int size = container.getContainerSize();
        String key = menuTypeKey != null ? menuTypeKey : keyForSize(size);
        if (key == null) {
            return null;
        }
        return switch (key) {
            case "minecraft:hopper" ->
                    new SimpleMenuProvider(
                            (id, inventory, player) -> new HopperMenu(id, inventory, container),
                            title);
            case "minecraft:generic_3x3" ->
                    new SimpleMenuProvider(
                            (id, inventory, player) -> new DispenserMenu(id, inventory, container),
                            title);
            default -> {
                if (key.startsWith("minecraft:generic_9x") && size % 9 == 0 && size <= 54) {
                    int rows = size / 9;
                    yield new SimpleMenuProvider(
                            (id, inventory, player) ->
                                    new ChestMenu(chestType(rows), id, inventory, container, rows),
                            title);
                }
                yield null;
            }
        };
    }

    /**
     * The access of a menu that has no block. {@code evaluate} answers nothing, so {@code
     * stillValid} stays true; {@code execute} runs at the player, which is what the vanilla menus
     * use to compute a result and to give their contents back when they close. {@link
     * ContainerLevelAccess#NULL} does neither: the contents were deleted.
     */
    private static ContainerLevelAccess atPlayer(Player player) {
        return new PlayerAccess(player, player.level(), player.blockPosition());
    }

    /**
     * See {@link #atPlayer}. {@code level} and {@code openedAt} are where the player stood when the
     * window opened, which Paper reports as the inventory's location.
     */
    record PlayerAccess(Player player, Level level, BlockPos openedAt)
            implements ContainerLevelAccess {
        @Override
        public <T> Optional<T> evaluate(BiFunction<Level, BlockPos, T> function) {
            return Optional.empty();
        }

        @Override
        public void execute(BiConsumer<Level, BlockPos> consumer) {
            consumer.accept(player.level(), player.blockPosition());
        }
    }

    /** A provider for a menu that needs no block. */
    static MenuProvider workstation(String key, Component title) {
        return switch (key) {
            case "minecraft:crafting" ->
                    new SimpleMenuProvider(
                            (id, inv, player) ->
                                    new net.minecraft.world.inventory.CraftingMenu(
                                            id, inv, atPlayer(player)),
                            title);
            case "minecraft:anvil" ->
                    new SimpleMenuProvider(
                            (id, inv, player) ->
                                    new net.minecraft.world.inventory.AnvilMenu(
                                            id, inv, atPlayer(player)),
                            title);
            case "minecraft:grindstone" ->
                    new SimpleMenuProvider(
                            (id, inv, player) ->
                                    new net.minecraft.world.inventory.GrindstoneMenu(
                                            id, inv, atPlayer(player)),
                            title);
            case "minecraft:loom" ->
                    new SimpleMenuProvider(
                            (id, inv, player) ->
                                    new net.minecraft.world.inventory.LoomMenu(
                                            id, inv, atPlayer(player)),
                            title);
            case "minecraft:cartography_table" ->
                    new SimpleMenuProvider(
                            (id, inv, player) ->
                                    new net.minecraft.world.inventory.CartographyTableMenu(
                                            id, inv, atPlayer(player)),
                            title);
            case "minecraft:smithing" ->
                    new SimpleMenuProvider(
                            (id, inv, player) ->
                                    new net.minecraft.world.inventory.SmithingMenu(
                                            id, inv, atPlayer(player)),
                            title);
            case "minecraft:stonecutter" ->
                    new SimpleMenuProvider(
                            (id, inv, player) ->
                                    new net.minecraft.world.inventory.StonecutterMenu(
                                            id, inv, atPlayer(player)),
                            title);
            default -> null;
        };
    }
}
