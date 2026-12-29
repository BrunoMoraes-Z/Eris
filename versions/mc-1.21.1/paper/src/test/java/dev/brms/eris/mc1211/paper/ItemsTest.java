// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.InventoryClick;
import dev.brms.eris.bridge.ItemSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.Event;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.CraftingInventory;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.material.Crops;
import org.bukkit.material.MaterialData;
import org.bukkit.material.Wool;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * M3 binding behaviour against a fake bridge: materials, stacks, metas, registries, inventories and
 * the item events (ADR-020). The lossless rule is checked with a modded item that carries a
 * component the binding cannot read.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class ItemsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private Plugin plugin;
    private final List<Event> seen = new ArrayList<>();
    private final Listener listener = new Listener() {};
    private boolean cancelClicks;
    private boolean cancelOpen;
    private boolean cancelDrags;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("hello"),
                plugins.resolve("hello.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        plugin = Bukkit.getPluginManager().getPlugin("Hello");
        for (Class<? extends Event> type :
                List.of(
                        InventoryClickEvent.class,
                        InventoryOpenEvent.class,
                        org.bukkit.event.inventory.InventoryCloseEvent.class,
                        org.bukkit.event.inventory.InventoryDragEvent.class,
                        org.bukkit.event.inventory.InventoryCreativeEvent.class,
                        org.bukkit.event.player.PlayerDropItemEvent.class,
                        org.bukkit.event.player.PlayerItemHeldEvent.class,
                        org.bukkit.event.entity.EntityPickupItemEvent.class)) {
            Bukkit.getPluginManager()
                    .registerEvent(
                            type,
                            listener,
                            EventPriority.NORMAL,
                            (l, event) -> {
                                seen.add(event);
                                if (event instanceof org.bukkit.event.Cancellable cancellable) {
                                    if (cancelDrags
                                            && (event
                                                            instanceof
                                                            org.bukkit.event.inventory
                                                                    .InventoryDragEvent
                                                    || event
                                                            instanceof
                                                            org.bukkit.event.inventory
                                                                    .InventoryCreativeEvent)) {
                                        cancellable.setCancelled(true);
                                    }
                                    if (event instanceof InventoryClickEvent && cancelClicks
                                            || event instanceof InventoryOpenEvent && cancelOpen) {
                                        cancellable.setCancelled(true);
                                    }
                                }
                            },
                            plugin);
        }
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private ItemStack gameStack(String key) {
        return ((ErisServer) Bukkit.getServer()).items().stack(ItemSnapshot.of(key, 1));
    }

    @Test
    void getDataOfAModernStackAnswersWithItsLegacyData() {
        for (ItemStack stack :
                List.of(new ItemStack(Material.STONE), gameStack("minecraft:stone"))) {
            assertThat(stack.getData().getItemType()).isEqualTo(Material.LEGACY_STONE);
        }
        assertThat(new ItemStack(Material.MELON).getData().getItemType())
                .isEqualTo(Material.LEGACY_MELON_BLOCK);
        assertThat(gameStack("minecraft:carrot").getData().getItemType())
                .isEqualTo(Material.LEGACY_CARROT_ITEM);
        for (ItemStack none :
                List.of(
                        new ItemStack(Material.NETHERITE_INGOT),
                        gameStack("minecraft:netherite_ingot"),
                        new ItemStack(Material.AIR),
                        gameStack("minecraft:air"))) {
            assertThat(none.getData().getItemType()).isEqualTo(Material.LEGACY_AIR);
        }
    }

    @Test
    void setDataChecksTheDataClassAndAGameStackKeepsAnsweringItsType() {
        ItemStack plain = new ItemStack(Material.STONE);
        ItemStack game = gameStack("minecraft:stone");
        for (ItemStack stack : List.of(plain, game)) {
            stack.setData(null);
            stack.setData(new MaterialData(stack.getType()));
            assertThatThrownBy(() -> stack.setData(new Wool(DyeColor.RED)))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(game.getData().getItemType()).isEqualTo(Material.LEGACY_STONE);

        game.setType(Material.AIR);
        assertThat(game.getData().getItemType()).isEqualTo(Material.LEGACY_AIR);
    }

    @Test
    void setDataWithNoKnownLegacyTypeDropsTheDataInsteadOfThrowing() {
        ItemStack wool = gameStack("minecraft:red_wool");

        wool.setData(new Wool(DyeColor.RED));

        assertThat(wool.getData().getItemType()).isEqualTo(Material.LEGACY_AIR);
    }

    @Test
    void setDataAcceptsTheDataClassOfARenamedType() {
        ItemStack wheat = gameStack("minecraft:wheat");

        wheat.setData(new Crops());

        assertThat(wheat.getData()).isInstanceOf(Crops.class);
    }

    @Test
    void theRenamedMaterialsConvertAsOnPaper() {
        Map<Material, Material> pairs =
                Map.ofEntries(
                        Map.entry(Material.MELON, Material.LEGACY_MELON_BLOCK),
                        Map.entry(Material.MELON_SLICE, Material.LEGACY_MELON),
                        Map.entry(Material.BRICK, Material.LEGACY_CLAY_BRICK),
                        Map.entry(Material.BRICKS, Material.LEGACY_BRICK),
                        Map.entry(Material.NETHER_BRICK, Material.LEGACY_NETHER_BRICK_ITEM),
                        Map.entry(Material.NETHER_BRICKS, Material.LEGACY_NETHER_BRICK),
                        Map.entry(Material.CARROT, Material.LEGACY_CARROT_ITEM),
                        Map.entry(Material.CARROTS, Material.LEGACY_CARROT),
                        Map.entry(Material.POTATO, Material.LEGACY_POTATO_ITEM),
                        Map.entry(Material.POTATOES, Material.LEGACY_POTATO),
                        Map.entry(Material.MAP, Material.LEGACY_EMPTY_MAP),
                        Map.entry(Material.FILLED_MAP, Material.LEGACY_MAP),
                        Map.entry(Material.FLOWER_POT, Material.LEGACY_FLOWER_POT_ITEM),
                        Map.entry(Material.POTTED_CACTUS, Material.LEGACY_FLOWER_POT),
                        Map.entry(Material.CARVED_PUMPKIN, Material.LEGACY_PUMPKIN),
                        Map.entry(Material.SHULKER_BOX, Material.LEGACY_PURPLE_SHULKER_BOX),
                        Map.entry(Material.DEAD_BUSH, Material.LEGACY_LONG_GRASS),
                        Map.entry(Material.SUGAR_CANE, Material.LEGACY_SUGAR_CANE_BLOCK),
                        Map.entry(Material.IRON_DOOR, Material.LEGACY_IRON_DOOR_BLOCK),
                        Map.entry(Material.WHEAT, Material.LEGACY_CROPS),
                        Map.entry(Material.CAKE, Material.LEGACY_CAKE_BLOCK));

        pairs.forEach((modern, legacy) -> {
            assertThat(Bukkit.getUnsafe().toLegacy(modern)).isEqualTo(legacy);
            assertThat(Bukkit.getUnsafe().fromLegacy(legacy)).isEqualTo(modern);
        });
        assertThat(Bukkit.getUnsafe().toLegacy(Material.PUMPKIN)).isEqualTo(Material.LEGACY_AIR);
        assertThat(Bukkit.getUnsafe().toLegacy(Material.PURPLE_SHULKER_BOX))
                .isEqualTo(Material.LEGACY_AIR);
        // What an old saved slice is loaded through.
        assertThat(Bukkit.getUnsafe().fromLegacy(new MaterialData(Material.LEGACY_MELON), true))
                .isEqualTo(Material.MELON_SLICE);
    }

    private <T> T last(Class<T> type) {
        for (int i = seen.size() - 1; i >= 0; i--) {
            if (type.isInstance(seen.get(i))) {
                return type.cast(seen.get(i));
            }
        }
        return null;
    }

    private final Map<String, FakeBridge.FakePlayer> fakes = new HashMap<>();

    private FakeBridge.FakePlayer fake(String name) {
        return fakes.computeIfAbsent(name, bridge::connect);
    }

    private Player player(String name) {
        return Bukkit.getPlayer(fake(name).uuid());
    }

    // --- materials and stacks --------------------------------------------------------------------

    @Test
    void everyPublicItemStackMemberIsOverriddenSoNoneReachesTheNullDelegate() {
        List<String> missing = new ArrayList<>();
        for (java.lang.reflect.Method method : ItemStack.class.getDeclaredMethods()) {
            int modifiers = method.getModifiers();
            if (!java.lang.reflect.Modifier.isPublic(modifiers)
                    || java.lang.reflect.Modifier.isStatic(modifiers)
                    || method.isSynthetic()) {
                continue;
            }
            try {
                ErisItemStack.class.getDeclaredMethod(method.getName(), method.getParameterTypes());
            } catch (NoSuchMethodException e) {
                missing.add(method.toString());
            }
        }
        assertThat(missing).isEmpty();
    }

    @Test
    void aVanillaStackReportsMaterialAmountAndMaxStack() {
        ItemStack stack = new ItemStack(Material.DIAMOND_SWORD, 1);

        assertThat(stack.getType()).isEqualTo(Material.DIAMOND_SWORD);
        assertThat(stack.getAmount()).isEqualTo(1);
        assertThat(stack.getMaxStackSize()).isEqualTo(1);
        assertThat(new ItemStack(Material.STICK, 5).getMaxStackSize()).isEqualTo(64);
        assertThat(new ItemStack(Material.AIR).isEmpty()).isTrue();
        assertThat(ItemStack.empty().getType()).isEqualTo(Material.AIR);
        assertThat(Material.STONE.isBlock()).isTrue();
        assertThat(Material.DIAMOND.isBlock()).isFalse();
    }

    @Test
    void stacksCompareByTypeAndComponentsNotByAmount() {
        ItemStack a = new ItemStack(Material.DIAMOND, 3);
        ItemStack b = new ItemStack(Material.DIAMOND, 7);
        assertThat(a.isSimilar(b)).isTrue();
        assertThat(a.equals(b)).isFalse();
        assertThat(a.equals(new ItemStack(Material.DIAMOND, 3))).isTrue();
        assertThat(a.hashCode()).isEqualTo(new ItemStack(Material.DIAMOND, 3).hashCode());
        assertThat(a.isSimilar(new ItemStack(Material.STICK, 3))).isFalse();
    }

    @Test
    void metaSettersEditOnlyTheirOwnComponent() {
        ItemStack stack = new ItemStack(Material.DIAMOND_SWORD);
        ItemMeta meta = stack.getItemMeta();
        meta.setDisplayName("\u00a7aHello");
        meta.setLore(List.of("one", "two"));
        meta.addEnchant(Enchantment.SHARPNESS, 3, true);
        meta.setCustomModelData(7);
        meta.setUnbreakable(true);
        ((org.bukkit.inventory.meta.Damageable) meta).setDamage(12);
        assertThat(stack.setItemMeta(meta)).isTrue();

        ItemMeta read = stack.getItemMeta();
        assertThat(read.getDisplayName()).isEqualTo("\u00a7aHello");
        assertThat(read.getLore()).containsExactly("one", "two");
        assertThat(read.getEnchantLevel(Enchantment.SHARPNESS)).isEqualTo(3);
        assertThat(stack.getEnchantments()).containsEntry(Enchantment.SHARPNESS, 3);
        assertThat(read.getCustomModelData()).isEqualTo(7);
        assertThat(read.isUnbreakable()).isTrue();
        assertThat(stack.getDurability()).isEqualTo((short) 12);
        assertThat(read.hasLore()).isTrue();

        read.setLore(null);
        read.removeEnchant(Enchantment.SHARPNESS);
        stack.setItemMeta(read);
        assertThat(stack.getItemMeta().hasLore()).isFalse();
        assertThat(stack.getItemMeta().hasEnchants()).isFalse();
        assertThat(stack.getItemMeta().getDisplayName()).isEqualTo("\u00a7aHello");
    }

    @Test
    void anUntouchedStackKeepsComponentsTheBindingCannotRead() {
        dev.brms.eris.bridge.OpaqueOrigin origin =
                new dev.brms.eris.bridge.OpaqueOrigin("native-origin");
        ItemSnapshot mod =
                new ItemSnapshot(
                        FakeItems.MODDED,
                        4,
                        Map.of("mod:energy", "{stored:1500L,max:5000L}", "minecraft:damage", "3"),
                        Set.of(),
                        origin);
        ItemStack stack = ((ErisServer) Bukkit.getServer()).items().stack(mod);

        // Edit one component through the meta, then read the snapshot back.
        stack.editMeta(meta -> meta.setCustomModelData(9));
        ItemSnapshot after = ((ErisItemStack) stack).snapshot();

        assertThat(after.typeKey()).isEqualTo(FakeItems.MODDED);
        assertThat(after.count()).isEqualTo(4);
        assertThat(after.set())
                .containsEntry("mod:energy", "{stored:1500L,max:5000L}")
                .containsEntry("minecraft:damage", "3")
                .containsKey("minecraft:custom_model_data");
        assertThat(after.origin()).isSameAs(origin);
        assertThat(((ErisItemStack) stack.clone()).snapshot().origin()).isSameAs(origin);
        assertThat(after.toString()).doesNotContain("native-origin");
    }

    @Test
    void aModdedItemIsNeverAirAndNeverEqualToAnotherModdedItem() {
        ItemStack widget =
                Registry.ITEM.get(NamespacedKey.fromString(FakeItems.MODDED)).createItemStack(2);

        assertThat(widget.getType()).isEqualTo(ErisItems.PLACEHOLDER);
        assertThat(widget.getType().isAir()).isFalse();
        assertThat(widget.isEmpty()).isFalse();
        assertThat(widget.getAmount()).isEqualTo(2);
        assertThat(widget.getMaxStackSize()).isEqualTo(16);
        assertThat(ErisItems.keyOf(widget).toString()).isEqualTo(FakeItems.MODDED);
        // The placeholder material built by a plugin is the vanilla item, not the modded one.
        ItemStack vanilla = new ItemStack(ErisItems.PLACEHOLDER, 2);
        assertThat(ErisItems.keyOf(vanilla).toString()).isEqualTo("minecraft:structure_void");
        assertThat(widget.isSimilar(vanilla)).isFalse();
        assertThat(widget.equals(vanilla)).isFalse();
    }

    @Test
    void asMetaForKeepsTheIdentityOfAModdedItem() {
        ItemStack widget =
                Registry.ITEM.get(NamespacedKey.fromString(FakeItems.MODDED)).createItemStack(1);
        widget.editMeta(meta -> meta.setDisplayName("Hi"));
        var factory = Bukkit.getItemFactory();

        for (ItemMeta meta :
                List.of(
                        factory.asMetaFor(widget.getItemMeta(), widget),
                        factory.asMetaFor(widget.getItemMeta(), widget.getType()))) {
            assertThat(((ErisItemMeta) meta).data().typeKey()).isEqualTo(FakeItems.MODDED);
            assertThat(meta.getDisplayName()).isEqualTo("Hi");
        }
        ItemMeta fromVanilla =
                factory.asMetaFor(new ItemStack(Material.DIAMOND).getItemMeta(), widget);
        assertThat(((ErisItemMeta) fromVanilla).data().typeKey()).isEqualTo(FakeItems.MODDED);

        // A real structure void stack and another material still get their own key.
        ItemMeta onVoid =
                factory.asMetaFor(widget.getItemMeta(), new ItemStack(Material.STRUCTURE_VOID));
        assertThat(((ErisItemMeta) onVoid).data().typeKey()).isEqualTo("minecraft:structure_void");
        ItemMeta onStick = factory.asMetaFor(widget.getItemMeta(), Material.STICK);
        assertThat(((ErisItemMeta) onStick).data().typeKey()).isEqualTo("minecraft:stick");
    }

    @Test
    void theMetaOfOneModdedItemDoesNotTurnAnotherIntoIt() {
        ItemStack widget =
                Registry.ITEM.get(NamespacedKey.fromString(FakeItems.MODDED)).createItemStack(1);
        widget.editMeta(meta -> meta.setDisplayName("Hi"));
        ErisItemStack gadget =
                ((ErisServer) Bukkit.getServer()).items().stack(ItemSnapshot.of("mod:gadget", 5));

        for (ItemMeta meta :
                List.of(
                        Bukkit.getItemFactory().asMetaFor(widget.getItemMeta(), gadget.getType()),
                        widget.getItemMeta())) {
            gadget.setItemMeta(null);
            assertThat(gadget.setItemMeta(meta)).isTrue();
            assertThat(ErisItems.keyOf(gadget).toString()).isEqualTo("mod:gadget");
            assertThat(gadget.getAmount()).isEqualTo(5);
            assertThat(gadget.getItemMeta().getDisplayName()).isEqualTo("Hi");
        }
    }

    @Test
    void serialisationKeepsTheKeyOfAModdedItem() {
        ItemStack widget =
                Registry.ITEM.get(NamespacedKey.fromString(FakeItems.MODDED)).createItemStack(3);
        widget.editMeta(meta -> meta.setDisplayName("Hi"));

        Map<String, Object> map = widget.serialize();
        ItemStack back = ItemStack.deserialize(map);

        assertThat(ErisItems.keyOf(back).toString()).isEqualTo(FakeItems.MODDED);
        assertThat(back.getAmount()).isEqualTo(3);
        assertThat(back.getItemMeta().getDisplayName()).isEqualTo("Hi");
        byte[] bytes = widget.serializeAsBytes();
        assertThat(ErisItems.keyOf(ItemStack.deserializeBytes(bytes)).toString())
                .isEqualTo(FakeItems.MODDED);
    }

    @Test
    void theItemFactoryParsesAnyRegisteredKey() {
        ItemStack stack = Bukkit.getItemFactory().createItemStack("mod:widget");
        assertThat(ErisItems.keyOf(stack).toString()).isEqualTo("mod:widget");
        assertThat(Bukkit.getItemFactory().createItemStack("diamond").getType())
                .isEqualTo(Material.DIAMOND);
        assertThatThrownBy(() -> Bukkit.getItemFactory().createItemStack("mod:nothing"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(Bukkit.getItemFactory().getItemMeta(Material.AIR)).isNull();
        assertThat(Bukkit.getItemFactory().getItemMeta(Material.STICK)).isNotNull();
    }

    @Test
    void registriesListModdedEntriesByKey() {
        assertThat(Registry.ITEM.get(NamespacedKey.minecraft("diamond"))).isNotNull();
        assertThat(Registry.ITEM.get(NamespacedKey.fromString("mod:widget"))).isNotNull();
        assertThat(Registry.ITEM.get(NamespacedKey.fromString("mod:nothing"))).isNull();
        assertThat(Registry.BLOCK.get(NamespacedKey.minecraft("stone"))).isNotNull();
        assertThat(Registry.ENCHANTMENT.get(NamespacedKey.minecraft("sharpness")))
                .isSameAs(Enchantment.SHARPNESS);
        assertThat(Enchantment.SHARPNESS.getMaxLevel()).isEqualTo(5);
        assertThat(Registry.MATERIAL.get(NamespacedKey.minecraft("stone")))
                .isEqualTo(Material.STONE);
    }

    // --- inventories
    // ------------------------------------------------------------------------------

    @Test
    void playerInventoryAddsStacksAndMergesLikePaper() {
        Player player = player("bob");
        PlayerInventory inventory = player.getInventory();

        assertThat(inventory.getSize()).isEqualTo(41);
        assertThat(inventory.getContents()).hasSize(41);
        assertThat(inventory.getStorageContents()).hasSize(36);
        assertThat(inventory.getItem(0)).isNull();

        Map<Integer, ItemStack> left = inventory.addItem(new ItemStack(Material.DIAMOND, 40));
        assertThat(left).isEmpty();
        left = inventory.addItem(new ItemStack(Material.DIAMOND, 40));
        assertThat(left).isEmpty();
        assertThat(inventory.getItem(0).getAmount()).isEqualTo(64);
        assertThat(inventory.getItem(1).getAmount()).isEqualTo(16);
        assertThat(inventory.contains(Material.DIAMOND, 80)).isTrue();
        assertThat(inventory.first(Material.DIAMOND)).isEqualTo(0);
        assertThat(inventory.firstEmpty()).isEqualTo(2);

        Map<Integer, ItemStack> missing =
                inventory.removeItem(new ItemStack(Material.DIAMOND, 100));
        assertThat(missing).hasSize(1);
        assertThat(missing.get(0).getAmount()).isEqualTo(20);
        assertThat(inventory.isEmpty()).isTrue();
    }

    @Test
    void anAddThatDoesNotFitReturnsTheLeftoverByArgumentIndex() {
        Player player = player("carol");
        PlayerInventory inventory = player.getInventory();
        for (int i = 0; i < 36; i++) {
            inventory.setItem(i, new ItemStack(Material.STICK, 64));
        }
        Map<Integer, ItemStack> left =
                inventory.addItem(
                        new ItemStack(Material.DIAMOND, 5), new ItemStack(Material.STICK, 3));
        assertThat(left).containsOnlyKeys(0, 1);
        assertThat(left.get(0).getAmount()).isEqualTo(5);
        assertThat(left.get(1).getAmount()).isEqualTo(3);
    }

    @Test
    void theBiomeKeyIsTheRegistryKeyOfTheBiomeAtThePosition() {
        org.bukkit.World world = Bukkit.getWorlds().get(0);
        world.setBiome(1, 2, 3, org.bukkit.block.Biome.DESERT);

        assertThat(Bukkit.getUnsafe().getBiomeKey(world, 1, 2, 3))
                .isEqualTo(NamespacedKey.minecraft("desert"));
    }

    @Test
    void modifyItemStackAppliesTheComponentsOfAGiveArgument() {
        ItemStack stick = new ItemStack(Material.STICK, 7);

        var named =
                Bukkit.getUnsafe()
                        .modifyItemStack(
                                stick, "stick[minecraft:custom_name='{\"text\":\"Edge\"}']");

        assertThat(named).isSameAs(stick);
        assertThat(named.getAmount()).isEqualTo(7);
        assertThat(named.getItemMeta().getDisplayName()).isEqualTo("Edge");
        // A component list without the item is no item argument: Paper logs it and changes nothing.
        ItemStack plain = new ItemStack(Material.STICK);
        Bukkit.getUnsafe().modifyItemStack(plain, "[minecraft:custom_name='{\"text\":\"x\"}']");
        assertThat(plain).isEqualTo(new ItemStack(Material.STICK));
    }

    @Test
    void anotherPlayersInventoryOpensAsThatPlayersInventory() {
        Player viewer = player("nina");
        Player target = player("olaf");

        var view = viewer.openInventory(target.getInventory());

        assertThat(view.getTopInventory()).isSameAs(target.getInventory());
        assertThat(view.getTopInventory().getHolder()).isEqualTo(target);
        assertThat(view.getTopInventory().getType()).isEqualTo(InventoryType.PLAYER);
        assertThat(view.getOriginalTitle()).isEqualTo("Player");
    }

    @Test
    void theRawSlotsOfAnotherPlayersInventoryAreTheMenusSlots() {
        Player viewer = player("quinn");
        Player owner = player("rosa");
        owner.getInventory().setItem(36, new ItemStack(Material.DIAMOND_SWORD));
        viewer.getInventory().setItem(9, new ItemStack(Material.DIAMOND, 3));
        viewer.getInventory().setItem(14, new ItemStack(Material.ENDER_PEARL, 4));

        var view = viewer.openInventory(owner.getInventory());

        // The menu shows 36 slots of the owner, so raw 36 is the viewer's first main slot.
        assertThat(view.getItem(36).getType()).isEqualTo(Material.DIAMOND);
        assertThat(view.getItem(41).getType()).isEqualTo(Material.ENDER_PEARL);
        view.setItem(36, null);
        assertThat(viewer.getInventory().getItem(9)).isNull();
        assertThat(owner.getInventory().getItem(36).getType()).isEqualTo(Material.DIAMOND_SWORD);
        assertThatThrownBy(() -> view.setItem(72, null))
                .isInstanceOf(IndexOutOfBoundsException.class);
        // As Paper: these count the 41 slots of the top inventory.
        assertThat(view.getInventory(36)).isSameAs(owner.getInventory());
        assertThat(view.convertSlot(41)).isEqualTo(9);
    }

    @Test
    void theDisplayNameKeepsItsTrailingCodeAndTheListNameDoesNot() {
        Player player = player("paul");

        player.setDisplayName("\u00a7cRed\u00a7r");
        player.setPlayerListName("\u00a7cRed\u00a7r");

        // Paper build 133: DisplayNames#getLegacy and CraftChatMessage.fromComponent.
        assertThat(player.getDisplayName()).isEqualTo("\u00a7cRed\u00a7r");
        assertThat(player.getPlayerListName()).isEqualTo("\u00a7cRed");
        player.setDisplayName(null);
        player.setPlayerListName("paul");
        assertThat(player.getDisplayName()).isEqualTo("paul");
        assertThat(player.getPlayerListName()).isEqualTo("paul");
    }

    @Test
    void aSnapshotHashesTypeAndCountOnly() {
        ItemSnapshot a =
                ItemSnapshot.of("minecraft:stick", 2).withComponent("minecraft:damage", "1");
        ItemSnapshot b =
                ItemSnapshot.of("minecraft:stick", 2).withComponent("minecraft:damage", "2");
        assertThat(a.hashCode()).isEqualTo(b.hashCode());
        assertThat(a).isNotEqualTo(b);
    }

    @Test
    void aModdedItemIsClampedToItsOwnMaximumWhenPlacedInAnEmptySlot() {
        PlayerInventory inventory = player("kate").getInventory();
        inventory.clear();
        ItemStack widgets =
                Registry.ITEM.get(NamespacedKey.fromString(FakeItems.MODDED)).createItemStack(40);
        Map<Integer, ItemStack> left = inventory.addItem(widgets);
        assertThat(left).isEmpty();
        assertThat(inventory.getItem(0).getAmount()).isEqualTo(16);
        assertThat(inventory.getItem(1).getAmount()).isEqualTo(16);
        assertThat(inventory.getItem(2).getAmount()).isEqualTo(8);
        // A vanilla item keeps Paper's behaviour: one oversize stack (checked against build 133).
        inventory.addItem(new ItemStack(Material.ENDER_PEARL, 20));
        assertThat(inventory.getItem(3).getAmount()).isEqualTo(20);
    }

    @Test
    void aDragAndACreativeWriteFireTheirEventsAndCanBeCancelled() {
        Player player = player("lena");
        Inventory gui = Bukkit.createInventory(null, 27, "Drag");
        player.openInventory(gui);
        seen.clear();
        var none = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        var drag =
                new dev.brms.eris.bridge.InventoryDrag(
                        fake("lena"),
                        ((ErisInventory) gui).bridge(),
                        List.of(1, 2),
                        List.of(none, none),
                        ItemSnapshot.of("minecraft:diamond", 10),
                        0);
        cancelDrags = true;
        try {
            bridge.inventoryHooks.drag.fire(drag);
        } finally {
            cancelDrags = false;
        }
        var event = last(org.bukkit.event.inventory.InventoryDragEvent.class);
        assertThat(event).isNotNull();
        assertThat(event.getNewItems()).containsOnlyKeys(1, 2);
        assertThat(event.getNewItems().get(1).getAmount()).isEqualTo(5);
        assertThat(event.getCursor()).isNull(); // all ten were placed
        assertThat(event.getOldCursor().getAmount()).isEqualTo(10);
        assertThat(drag.cancelled()).isTrue();

        var creative =
                new dev.brms.eris.bridge.InventoryCreative(
                        fake("lena"), 36, ItemSnapshot.of("minecraft:diamond", 64));
        cancelDrags = true;
        try {
            bridge.inventoryHooks.creative.fire(creative);
        } finally {
            cancelDrags = false;
        }
        assertThat(last(org.bukkit.event.inventory.InventoryCreativeEvent.class)).isNotNull();
        assertThat(creative.cancelled()).isTrue();
        player.closeInventory();
    }

    @Test
    void aSlotReadIsALiveMirror() {
        Player player = player("dave");
        PlayerInventory inventory = player.getInventory();
        inventory.setItem(3, new ItemStack(Material.STICK, 10));

        ItemStack mirror = inventory.getItem(3);
        mirror.setAmount(4);

        assertThat(inventory.getItem(3).getAmount()).isEqualTo(4);
        mirror.setAmount(0);
        assertThat(inventory.getItem(3)).isNull();
    }

    @Test
    void armorOffHandAndHeldSlotUseBukkitIndexes() {
        Player player = player("erin");
        PlayerInventory inventory = player.getInventory();
        inventory.setHelmet(new ItemStack(Material.DIAMOND));
        inventory.setItemInOffHand(new ItemStack(Material.STICK));
        inventory.setHeldItemSlot(4);
        inventory.setItemInMainHand(new ItemStack(Material.STONE, 2));

        assertThat(inventory.getItem(39).getType()).isEqualTo(Material.DIAMOND);
        assertThat(inventory.getItem(40).getType()).isEqualTo(Material.STICK);
        assertThat(inventory.getItem(4).getType()).isEqualTo(Material.STONE);
        assertThat(inventory.getItemInHand().getAmount()).isEqualTo(2);
        assertThat(inventory.getArmorContents()[3].getType()).isEqualTo(Material.DIAMOND);
        assertThat(inventory.getBoots()).isNull();
        assertThat(inventory.getHeldItemSlot()).isEqualTo(4);
        assertThat(inventory.getHolder()).isSameAs(player);
    }

    @Test
    void customInventoriesKeepTheirHolderAndOpenWithEvents() {
        Player player = player("frank");
        org.bukkit.inventory.InventoryHolder holder = () -> null;
        Inventory gui = Bukkit.createInventory(holder, 27, "Shop");
        gui.setItem(0, new ItemStack(Material.DIAMOND, 2));
        seen.clear();

        var view = player.openInventory(gui);

        assertThat(view).isNotNull();
        assertThat(view.getTopInventory()).isEqualTo(gui);
        assertThat(view.getTopInventory().getHolder()).isSameAs(holder);
        assertThat(view.getTitle()).isEqualTo("Shop");
        assertThat(last(InventoryOpenEvent.class)).isNotNull();
        assertThat(gui.getViewers()).containsExactly(player);
        assertThat(player.getOpenInventory().getTopInventory().getHolder()).isSameAs(holder);

        player.closeInventory();
        assertThat(last(org.bukkit.event.inventory.InventoryCloseEvent.class)).isNotNull();
        assertThat(gui.getViewers()).isEmpty();
    }

    @Test
    void aCancelledOpenReturnsNull() {
        Player player = player("gina");
        Inventory gui = Bukkit.createInventory(null, 9, "Locked");
        cancelOpen = true;
        try {
            assertThat(player.openInventory(gui)).isNull();
        } finally {
            cancelOpen = false;
        }
    }

    @Test
    void createInventoryRejectsABadSize() {
        assertThatThrownBy(() -> Bukkit.createInventory(null, 10))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aClickFiresACancellableEvent() {
        Player player = player("hank");
        Inventory gui = Bukkit.createInventory(null, 27, "Click");
        gui.setItem(2, new ItemStack(Material.DIAMOND));
        player.openInventory(gui);
        seen.clear();

        InventoryClick click =
                new InventoryClick(
                        fake("hank"),
                        ((ErisInventory) gui).bridge(),
                        2,
                        dev.brms.eris.bridge.ClickKind.LEFT,
                        -1,
                        ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0),
                        ItemSnapshot.of("minecraft:diamond", 1));
        cancelClicks = true;
        try {
            bridge.inventoryHooks.click.fire(click);
        } finally {
            cancelClicks = false;
        }

        InventoryClickEvent event = last(InventoryClickEvent.class);
        assertThat(event).isNotNull();
        assertThat(event.getRawSlot()).isEqualTo(2);
        assertThat(event.getCurrentItem().getType()).isEqualTo(Material.DIAMOND);
        assertThat(event.getAction())
                .isEqualTo(org.bukkit.event.inventory.InventoryAction.PICKUP_ALL);
        assertThat(click.cancelled()).isTrue();
        player.closeInventory();
    }

    private InventoryClickEvent ownClick(String name, int raw) {
        seen.clear();
        var none = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        bridge.inventoryHooks.click.fire(
                new InventoryClick(
                        fake(name),
                        fake(name).inventory(),
                        raw,
                        dev.brms.eris.bridge.ClickKind.LEFT,
                        -1,
                        none,
                        none));
        return last(InventoryClickEvent.class);
    }

    @Test
    void theOwnScreenHasTheCraftingInventoryOnTopAsOnPaper() {
        Player player = player("olga");
        player.getInventory().setHelmet(new ItemStack(Material.DIAMOND));
        player.getInventory().setItemInOffHand(new ItemStack(Material.STICK));
        player.getInventory().setItem(0, new ItemStack(Material.STONE));

        var view = player.getOpenInventory();
        assertThat(view.getType()).isEqualTo(InventoryType.CRAFTING);
        assertThat(view.getTopInventory().getType()).isEqualTo(InventoryType.CRAFTING);
        assertThat(view.getTopInventory()).isInstanceOf(CraftingInventory.class);
        assertThat(view.getTopInventory().getSize()).isEqualTo(5);
        assertThat(view.getTopInventory().getHolder()).isEqualTo(player);
        assertThat(view.countSlots()).isEqualTo(46);

        int[][] slots = {
            {0, 0}, {4, 4}, {5, 39}, {8, 36}, {9, 9}, {35, 35}, {36, 0}, {44, 8}, {45, 40}
        };
        for (int[] pair : slots) {
            assertThat(view.convertSlot(pair[0])).as("raw " + pair[0]).isEqualTo(pair[1]);
        }
        assertThat(view.getItem(5).getType()).isEqualTo(Material.DIAMOND);
        assertThat(view.getItem(36).getType()).isEqualTo(Material.STONE);
        assertThat(view.getItem(45).getType()).isEqualTo(Material.STICK);

        var result = ownClick("olga", 0);
        assertThat(result.getSlotType()).isEqualTo(InventoryType.SlotType.RESULT);
        assertThat(result.getClickedInventory()).isEqualTo(result.getView().getTopInventory());
        var grid = ownClick("olga", 1);
        assertThat(grid.getSlotType()).isEqualTo(InventoryType.SlotType.CRAFTING);
        assertThat(grid.getCurrentItem().getType()).isEqualTo(Material.AIR);
        grid.setCurrentItem(new ItemStack(Material.STICK, 3));
        assertThat(view.getTopInventory().getItem(1).getAmount()).isEqualTo(3);
        var armor = ownClick("olga", 8);
        assertThat(armor.getSlotType()).isEqualTo(InventoryType.SlotType.ARMOR);
        assertThat(armor.getClickedInventory()).isEqualTo(player.getInventory());
        assertThat(armor.getSlot()).isEqualTo(36);
        armor.setCurrentItem(new ItemStack(Material.STONE));
        assertThat(player.getInventory().getBoots().getType()).isEqualTo(Material.STONE);
        assertThat(ownClick("olga", 20).getSlotType()).isEqualTo(InventoryType.SlotType.CONTAINER);
        assertThat(ownClick("olga", 45).getSlotType()).isEqualTo(InventoryType.SlotType.QUICKBAR);

        // A slot a mod appended to the menu is no slot of the player's inventory.
        var appended = ownClick("olga", 46);
        assertThat(appended.getClickedInventory()).isNull();
        assertThatThrownBy(() -> appended.getView().setItem(46, new ItemStack(Material.STICK)))
                .isInstanceOf(IndexOutOfBoundsException.class);
        assertThat(player.getInventory().getItem(19)).isNull();

        // Opening the own screen again opens nothing.
        player.openInventory(view);
        assertThat(player.getOpenInventory().getType()).isEqualTo(InventoryType.CRAFTING);
        assertThat(player.openInventory(view.getTopInventory())).isNull();

        seen.clear();
        player.closeInventory();
        var closed = last(org.bukkit.event.inventory.InventoryCloseEvent.class);
        assertThat(closed.getInventory().getType()).isEqualTo(InventoryType.CRAFTING);
    }

    @Test
    void aKeptGridOfAnEarlierSessionIsNotHandedOutAgain() {
        Player before = player("rosa");
        Inventory kept = before.getOpenInventory().getTopInventory();
        bridge.quit.fire(new dev.brms.eris.bridge.PlayerQuit(fake("rosa")));
        fakes.remove("rosa");

        Player after = player("rosa");
        Inventory grid = after.getOpenInventory().getTopInventory();

        assertThat(grid).isNotSameAs(kept);
        assertThat(grid.getHolder()).isSameAs(after);
        grid.setItem(1, new ItemStack(Material.STONE, 2));
        assertThat(fake("rosa").craftingGrid().orElseThrow().get(1).count()).isEqualTo(2);
    }

    @Test
    void aDragInTheOwnScreenUsesItsSlotsAndCanBeCancelled() {
        player("sam");
        seen.clear();
        var none = ItemSnapshot.of(ItemSnapshot.EMPTY_KEY, 0);
        var drag =
                new dev.brms.eris.bridge.InventoryDrag(
                        fake("sam"),
                        fake("sam").inventory(),
                        List.of(1, 2, 36, 45),
                        List.of(none, none, none, none),
                        ItemSnapshot.of("minecraft:diamond", 8),
                        0);
        cancelDrags = true;
        try {
            bridge.inventoryHooks.drag.fire(drag);
        } finally {
            cancelDrags = false;
        }

        var event = last(org.bukkit.event.inventory.InventoryDragEvent.class);
        assertThat(event.getView().getType()).isEqualTo(InventoryType.CRAFTING);
        assertThat(event.getRawSlots()).containsExactlyInAnyOrder(1, 2, 36, 45);
        assertThat(event.getInventorySlots()).containsExactlyInAnyOrder(1, 2, 0, 40);
        assertThat(event.getNewItems().get(45).getAmount()).isEqualTo(2);
        assertThat(drag.cancelled()).isTrue();
    }

    @Test
    void aMenuWithoutAContainerKeepsItsOwnSlots() {
        Player player = player("pia");
        fake("pia").view =
                new dev.brms.eris.bridge.OpenView(
                        java.util.Optional.empty(), "Mod", "eris:unnamed");
        try {
            var event = ownClick("pia", 1);
            assertThat(event.getView().getTopInventory()).isEqualTo(player.getInventory());
            assertThat(event.getClickedInventory()).isEqualTo(player.getInventory());
            assertThat(player.getOpenInventory().getTopInventory())
                    .isEqualTo(player.getInventory());
        } finally {
            fake("pia").view =
                    new dev.brms.eris.bridge.OpenView(java.util.Optional.empty(), "Crafting", null);
        }
    }

    @Test
    void theCreativeEventSeesTheOwnScreenAsPaperSendsIt() {
        Player player = player("quin");
        player.setGameMode(org.bukkit.GameMode.CREATIVE);
        Object[][] cases = {
            {-1, -999, InventoryType.SlotType.OUTSIDE},
            {1, 1, InventoryType.SlotType.CONTAINER},
            {5, 5, InventoryType.SlotType.ARMOR},
            {36, 36, InventoryType.SlotType.QUICKBAR}
        };
        for (Object[] one : cases) {
            seen.clear();
            bridge.inventoryHooks.creative.fire(
                    new dev.brms.eris.bridge.InventoryCreative(
                            fake("quin"),
                            (Integer) one[0],
                            ItemSnapshot.of("minecraft:diamond", 1)));
            var event = last(org.bukkit.event.inventory.InventoryCreativeEvent.class);
            assertThat(event.getRawSlot()).isEqualTo((int) (Integer) one[1]);
            assertThat(event.getSlotType()).isEqualTo(one[2]);
            assertThat(event.getView().getType()).isEqualTo(InventoryType.CREATIVE);
        }
    }

    @Test
    void theHeldAndDropHooksFireTheirEvents() {
        Player player = player("ivy");
        seen.clear();
        var change = new dev.brms.eris.bridge.HeldSlotChange(fake("ivy"), 0, 5);
        bridge.inventoryHooks.held.fire(change);
        var held = last(org.bukkit.event.player.PlayerItemHeldEvent.class);
        assertThat(held.getPreviousSlot()).isEqualTo(0);
        assertThat(held.getNewSlot()).isEqualTo(5);
        assertThat(change.cancelled()).isFalse();

        FakeItems.FakeItemEntity entity =
                new FakeItems.FakeItemEntity(bridge, ItemSnapshot.of("minecraft:diamond", 3));
        var drop = new dev.brms.eris.bridge.ItemDrop(fake("ivy"), entity, entity.stack);
        bridge.inventoryHooks.drop.fire(drop);
        var event = last(org.bukkit.event.player.PlayerDropItemEvent.class);
        assertThat(event.getItemDrop().getItemStack().getAmount()).isEqualTo(3);
        assertThat(event.getPlayer()).isSameAs(player);
    }

    @Test
    void inventoryAccessOffTheServerThreadFailsLikePaper() throws Exception {
        Player player = player("jack");
        PlayerInventory inventory = player.getInventory();
        Throwable[] failure = new Throwable[1];
        Thread thread =
                new Thread(() -> {
                    try {
                        inventory.getItem(0);
                    } catch (Throwable t) {
                        failure[0] = t;
                    }
                });
        thread.start();
        thread.join();
        assertThat(failure[0])
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("Asynchronous");
    }

    @SuppressWarnings("unused")
    private static Map<String, String> unused() {
        return new HashMap<>();
    }

    /** Reads go through peek, so they never generate a pending loot table; writes use get. */
    @Test
    void readingAnInventoryNeverCallsGet() {
        var real = ((ErisInventory) Bukkit.createInventory(null, 9, "Peek")).bridge();
        var calls = new ArrayList<String>();
        var counting =
                (dev.brms.eris.bridge.InventoryBridge)
                        java.lang.reflect.Proxy.newProxyInstance(
                                getClass().getClassLoader(),
                                new Class<?>[] {dev.brms.eris.bridge.InventoryBridge.class},
                                (proxy, method, args) -> {
                                    calls.add(method.getName());
                                    // The fake has no loot: its peek is the interface default.
                                    return method.getName().equals("peek")
                                            ? real.get((int) args[0])
                                            : method.invoke(real, args);
                                });
        Inventory inventory = new ErisInventory((ErisServer) Bukkit.getServer(), counting, null) {};
        ItemStack diamond = new ItemStack(Material.DIAMOND);

        inventory.getContents();
        inventory.getStorageContents();
        inventory.contains(Material.DIAMOND);
        inventory.contains(Material.DIAMOND, 1);
        inventory.contains(diamond);
        inventory.contains(diamond, 1);
        inventory.containsAtLeast(diamond, 1);
        inventory.all(Material.DIAMOND);
        inventory.all(diamond);
        inventory.first(diamond);
        inventory.firstEmpty();
        assertThat(calls).doesNotContain("get").contains("peek");

        calls.clear();
        inventory.addItem(diamond);
        assertThat(calls).contains("get", "set").doesNotContain("peek");
    }

    /** As on Paper, what removeItem cannot take does not count. */
    @Test
    void containsAtLeastIgnoresArmorAndOffHand() {
        PlayerInventory inventory = player("offhand").getInventory();
        inventory.setItem(40, new ItemStack(Material.DIAMOND, 5));

        assertThat(inventory.containsAtLeast(new ItemStack(Material.DIAMOND), 1)).isFalse();
    }
}
