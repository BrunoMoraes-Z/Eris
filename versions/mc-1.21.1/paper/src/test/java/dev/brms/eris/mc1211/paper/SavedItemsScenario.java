// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.ItemSnapshot;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Items saved by the build that had no constant for mod items (ADR-029 Amendment A, rule A4), read
 * back with and without one. The files under {@code saved-items/} were written by that build and
 * must not be regenerated.
 *
 * <p>Public so that {@link SavedModItemsWithConstantTest} can call it in its own class loader.
 */
@SuppressWarnings("deprecation")
public final class SavedItemsScenario {

    private static final String WIDGET = FakeItems.MODDED;

    /** The name the earlier build wrote for a stack of its own, without and with the facade. */
    private static final String DETACHED_ALIAS = "dev.brms.eris.mc1211.paper.ErisObjects$1";

    /** Every other class name a build wrote for a stack, on either side of ADR-044 and ADR-049. */
    private static final List<String> OTHER_ALIASES =
            List.of(
                    "dev.brms.eris.mc1211.paper.ErisObjects$2",
                    "dev.brms.eris.mc1211.paper.ErisObjects$3",
                    "dev.brms.eris.mc1211.paper.CraftFacade$1",
                    "dev.brms.eris.mc1211.paper.CraftFacade$2",
                    "dev.brms.eris.mc1211.paper.CraftFacade$3",
                    "org.bukkit.craftbukkit.inventory.CraftItemStack");

    /** Mod entries under {@code minecraft:} whose names give them a meta of their own kind. */
    private static final List<String> KINDS = List.of("old_sign", "old_shulker_box", "old_banner");

    private final ErisServer server;

    /** What a {@code mod:widget} stack reports: its constant, or the placeholder. */
    private final Material widgetType;

    /** The same for {@code minecraft:old_thing}, a mod entry under {@code minecraft:}. */
    private final Material oldThingType;

    private SavedItemsScenario(ErisServer server, Material widgetType, Material oldThingType) {
        this.server = server;
        this.widgetType = widgetType;
        this.oldThingType = oldThingType;
    }

    public static void run(boolean withConstant, Path plugins)
            throws IOException, InvalidConfigurationException {
        FakeBridge bridge = new FakeBridge();
        if (withConstant) {
            // The mod is installed, so its item under minecraft: is registered like mod:widget.
            bridge.items.add("minecraft:old_thing", 64, 0, null);
            for (String path : KINDS) {
                bridge.items.add("minecraft:" + path, 64, 0, null);
            }
            ModdedMaterials.publish(
                    bridge.items::keys,
                    bridge.items::item,
                    plugins.toAbsolutePath().getParent(),
                    System.getLogger("eris-test"));
        }
        PaperBinding binding =
                new PaperBinding(
                        bridge,
                        SavedItemsScenario.class.getClassLoader(),
                        Files.createDirectories(plugins),
                        System.getLogger("eris-test"));
        binding.start();
        try {
            Material constant = Material.getMaterial("MOD_WIDGET");
            assertThat(constant != null).isEqualTo(withConstant);
            SavedItemsScenario scenario =
                    new SavedItemsScenario(
                            (ErisServer) Bukkit.getServer(),
                            withConstant ? constant : Material.STRUCTURE_VOID,
                            withConstant
                                    ? Material.getMaterial("MINECRAFT_OLD_THING")
                                    : Material.STRUCTURE_VOID);
            scenario.yamlWrittenBeforeStillLoads(resource("before.yml"));
            // Another kind of stack, or the CraftBukkit facade: the class name differs and nothing
            // else. A mod item must keep its key under every one of them.
            for (String alias : OTHER_ALIASES) {
                scenario.yamlWrittenBeforeStillLoads(
                        resource("before.yml").replace(DETACHED_ALIAS, alias));
            }
            scenario.modItemsOfAMetaKindKeepKeyAndComponents(withConstant);
            scenario.everyStackIsSavedAsAnItemStack();
            scenario.bytesWrittenBeforeStillLoad();
            scenario.aLoadedMetaMovesToAPlaceholderStack();
            scenario.aModItemWithoutComponentsSurvivesBeingSavedTwice();
            scenario.vanillaItemsAreSavedAsPaperWritesThem();
            if (withConstant) {
                scenario.theConstantIsTheModItem(constant);
            }
        } finally {
            binding.close();
        }
    }

    private void yamlWrittenBeforeStillLoads(String text) throws InvalidConfigurationException {
        YamlConfiguration saved = load(text);

        ItemStack named = saved.getItemStack("named");
        assertItem(named, WIDGET, 3, widgetType);
        assertThat(named.getItemMeta().getDisplayName()).isEqualTo("Hi");
        assertItem(saved.getItemStack("plain"), WIDGET, 1, widgetType);
        // A mod that is gone, and a mod key under minecraft: that Paper has no constant for.
        ItemStack gone = saved.getItemStack("gone");
        assertItem(gone, "mod:gone", 2, Material.STRUCTURE_VOID);
        assertThat(snapshot(gone).set())
                .containsEntry("mod:energy", "{stored:1500L}")
                .containsEntry("minecraft:damage", "3");
        assertItem(saved.getItemStack("minecraftmod"), "minecraft:old_thing", 1, oldThingType);
        assertItem(
                saved.getItemStack("voidblock"),
                "minecraft:structure_void",
                4,
                Material.STRUCTURE_VOID);
        assertItem(
                saved.getItemStack("sword"), "minecraft:diamond_sword", 1, Material.DIAMOND_SWORD);

        assertItem(saved.getItemStack("plainclass"), WIDGET, 3, widgetType);

        for (String name : saved.getKeys(false)) {
            ItemStack loaded = saved.getItemStack(name);
            YamlConfiguration out = new YamlConfiguration();
            out.set(name, loaded);
            assertThat(out.saveToString())
                    .as(name)
                    .contains("==: org.bukkit.inventory.ItemStack")
                    .doesNotContain("dev.brms")
                    .doesNotContain("craftbukkit");
            ItemStack again = roundTrip(roundTrip(loaded));
            assertThat(snapshot(again)).as(name).isEqualTo(snapshot(loaded));
        }
    }

    /**
     * Stacks as the earlier build wrote them for mod entries whose meta has a subtype: the
     * placeholder does not take that subtype, so the item has to be found first.
     */
    private void modItemsOfAMetaKindKeepKeyAndComponents(boolean withConstant)
            throws InvalidConfigurationException {
        for (String path : KINDS) {
            String key = "minecraft:" + path;
            Material type =
                    withConstant
                            ? Material.getMaterial("MINECRAFT_" + path.toUpperCase(Locale.ROOT))
                            : Material.STRUCTURE_VOID;
            YamlConfiguration saved =
                    load(
                            """
                            item:
                              ==: %s
                              v: 3955
                              type: STRUCTURE_VOID
                              amount: 3
                              meta:
                                ==: ItemMeta
                                meta-type: UNSPECIFIC
                                eris-type: %s
                                eris-components:
                                  minecraft:custom_data: '{shop:1}'
                                  minecraft:block_entity_data: '{id:"minecraft:sign"}'
                                eris-removed: []
                            """
                                    .formatted(DETACHED_ALIAS, key));
            ItemStack loaded = saved.getItemStack("item");
            assertItem(loaded, key, 3, type);
            Map<String, String> components = snapshot(loaded).set();
            assertThat(components).as(path).containsEntry("minecraft:custom_data", "{shop:1}");
            assertThat(components).as(path).containsKey("minecraft:block_entity_data");
            ItemStack again = roundTrip(roundTrip(loaded));
            assertThat(snapshot(again)).as(path).isEqualTo(snapshot(loaded));

            ItemMeta meta = loaded.getItemMeta();
            assertThat(Bukkit.getItemFactory().isApplicable(meta, Material.STRUCTURE_VOID))
                    .isTrue();
            ItemStack moved = server.items().stack(ItemSnapshot.of("minecraft:structure_void", 1));
            assertThat(moved.setItemMeta(meta)).isTrue();
            assertThat(snapshot(moved).typeKey()).isEqualTo(key);
            assertThat(snapshot(moved).set()).isEqualTo(snapshot(loaded).set());
        }
    }

    private void bytesWrittenBeforeStillLoad() throws IOException {
        Map<String, String> saved =
                resource("before-bytes.txt")
                        .lines()
                        .map(line -> line.split("=", 2))
                        .collect(Collectors.toMap(row -> row[0], row -> row[1]));
        ItemStack named = fromBytes(saved.get("named"));
        assertItem(named, WIDGET, 3, widgetType);
        assertThat(named.getItemMeta().getDisplayName()).isEqualTo("Hi");
        assertItem(fromBytes(saved.get("plain")), WIDGET, 1, widgetType);
        // Bytes hold the key and no placeholder: the game cannot parse an item that is not
        // registered (McItems#fromSnbt answers empty, as the fake), with or without this change.
        assertThatThrownBy(() -> fromBytes(saved.get("gone")))
                .isInstanceOf(IllegalArgumentException.class);
        assertItem(
                fromBytes(saved.get("voidblock")),
                "minecraft:structure_void",
                4,
                Material.STRUCTURE_VOID);
    }

    /** As Paper, so that a later build or another server can read the file. */
    private void everyStackIsSavedAsAnItemStack() throws InvalidConfigurationException {
        ItemStack detached = server.items().stack(ItemSnapshot.of(WIDGET, 2));
        Inventory inventory = Bukkit.createInventory(null, 9);
        inventory.setItem(0, detached);
        ItemStack mirror = inventory.getItem(0);
        for (ItemStack stack :
                new ItemStack[] {
                    detached,
                    mirror,
                    detached.clone(),
                    Bukkit.getItemFactory().createItemStack(WIDGET)
                }) {
            YamlConfiguration out = new YamlConfiguration();
            out.set("item", stack);
            assertThat(out.saveToString())
                    .contains("==: org.bukkit.inventory.ItemStack")
                    .doesNotContain("dev.brms");
            assertThat(key(roundTrip(stack))).isEqualTo(WIDGET);
        }
    }

    /** ChestShop builds an old sign's item this way, from the meta of a stored stack. */
    private void aLoadedMetaMovesToAPlaceholderStack()
            throws IOException, InvalidConfigurationException {
        YamlConfiguration saved = load(resource("before.yml"));
        for (String name : new String[] {"named", "plain", "gone", "minecraftmod"}) {
            ItemStack loaded = saved.getItemStack(name);
            String key = key(loaded);
            ItemMeta meta = loaded.getItemMeta();

            ItemStack moved = new ItemStack(Material.STRUCTURE_VOID);
            assertThat(moved.setItemMeta(meta)).isTrue();
            assertThat(key(moved)).as(name).isEqualTo(key);
            assertThat(key(roundTrip(moved))).as(name).isEqualTo(key);

            ItemMeta onPlaceholder =
                    Bukkit.getItemFactory().asMetaFor(meta, Material.STRUCTURE_VOID);
            assertThat(((ErisItemMeta) onPlaceholder).data().typeKey()).as(name).isEqualTo(key);

            // A stack class of a plugin's own, read through the public API only.
            ItemStack own =
                    new ItemStack(Material.STRUCTURE_VOID) {
                        @Override
                        public Material getType() {
                            return Material.STRUCTURE_VOID;
                        }

                        @Override
                        public ItemMeta getItemMeta() {
                            return meta;
                        }
                    };
            assertThat(key(own)).as(name).isEqualTo(key);
        }

        // Another mod item does not turn into it.
        ItemStack gadget = server.items().stack(ItemSnapshot.of("mod:gadget", 5));
        gadget.setItemMeta(saved.getItemStack("named").getItemMeta());
        assertThat(key(gadget)).isEqualTo("mod:gadget");

        // A vanilla meta on a real structure void leaves it a structure void.
        ItemStack onVoid = new ItemStack(Material.STRUCTURE_VOID);
        onVoid.setItemMeta(saved.getItemStack("sword").getItemMeta());
        assertThat(key(onVoid)).isEqualTo("minecraft:structure_void");
    }

    /** A deserialised stack is Bukkit's own class, which asks the item factory for "has meta". */
    private void aModItemWithoutComponentsSurvivesBeingSavedTwice()
            throws IOException, InvalidConfigurationException {
        for (String key : new String[] {WIDGET, "mod:gone", "minecraft:old_thing"}) {
            ItemStack fresh = server.items().stack(ItemSnapshot.of(key, 1));
            ItemStack once = roundTrip(fresh);
            assertThat(once).isNotInstanceOf(ErisItemStack.class);
            assertThat(key(once)).isEqualTo(key);
            assertThat(key(roundTrip(once))).isEqualTo(key);
            assertThat(key(roundTrip(roundTrip(once.clone())))).isEqualTo(key);
        }
    }

    /**
     * The files of the earlier build load, and vanilla items are saved again in the form Paper
     * reads (no {@code eris-components}), which loads as the same items.
     */
    private void vanillaItemsAreSavedAsPaperWritesThem()
            throws IOException, InvalidConfigurationException {
        YamlConfiguration saved = load(resource("before.yml"));
        for (String name : new String[] {"voidblock", "sword"}) {
            ItemStack stack = server.items().stack(snapshot(saved.getItemStack(name)));
            YamlConfiguration out = new YamlConfiguration();
            out.set("item", stack);
            assertThat(out.saveToString())
                    .contains("==: org.bukkit.inventory.ItemStack")
                    .contains("meta-type: UNSPECIFIC")
                    .doesNotContain("eris-components");
            assertThat(snapshot(roundTrip(stack))).as(name).isEqualTo(snapshot(stack));
        }
        assertThat(
                        Bukkit.getItemFactory()
                                .equals(new ItemStack(Material.STICK).getItemMeta(), null))
                .isTrue();
        assertThat(
                        Bukkit.getItemFactory()
                                .equals(null, new ItemStack(Material.STRUCTURE_VOID).getItemMeta()))
                .isTrue();
    }

    private void theConstantIsTheModItem(Material constant)
            throws IOException, InvalidConfigurationException {
        assertThat(constant.getKey().asString()).isEqualTo(WIDGET);
        assertThat(MaterialMapping.keyOf(constant)).isEqualTo(WIDGET);
        assertThat(MaterialMapping.materialOf(WIDGET)).isSameAs(constant);
        assertThat(MaterialMapping.isVanilla(WIDGET)).isFalse();
        assertThat(MaterialMapping.materialOf("minecraft:old_thing")).isSameAs(oldThingType);
        assertThat(MaterialMapping.isVanilla("minecraft:old_thing")).isFalse();

        ItemStack built = new ItemStack(constant, 4);
        assertItem(built, WIDGET, 4, constant);
        assertThat(built.serialize()).containsEntry("type", "MOD_WIDGET");
        assertItem(roundTrip(roundTrip(built)), WIDGET, 4, constant);
        assertThat(((ErisItemMeta) Bukkit.getItemFactory().getItemMeta(constant)).data().typeKey())
                .isEqualTo(WIDGET);
    }

    private void assertItem(ItemStack stack, String key, int amount, Material type) {
        assertThat(key(stack)).isEqualTo(key);
        assertThat(stack.getAmount()).isEqualTo(amount);
        assertThat(stack.getType()).isEqualTo(type);
    }

    private ItemSnapshot snapshot(ItemStack stack) {
        return server.items().snapshotOf(stack);
    }

    private String key(ItemStack stack) {
        return snapshot(stack).typeKey();
    }

    private static ItemStack fromBytes(String text) {
        return ItemStack.deserializeBytes(text.getBytes(StandardCharsets.UTF_8));
    }

    private static ItemStack roundTrip(ItemStack stack) throws InvalidConfigurationException {
        YamlConfiguration out = new YamlConfiguration();
        out.set("item", stack);
        return load(out.saveToString()).getItemStack("item");
    }

    private static YamlConfiguration load(String text) throws InvalidConfigurationException {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.loadFromString(text);
        return yaml;
    }

    private static String resource(String name) {
        try (InputStream in =
                SavedItemsScenario.class.getResourceAsStream("/saved-items/" + name)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
