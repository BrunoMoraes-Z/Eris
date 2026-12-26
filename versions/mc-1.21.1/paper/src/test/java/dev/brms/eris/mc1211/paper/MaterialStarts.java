// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.ItemSnapshot;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.IntStream;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.ItemMeta;

/**
 * Server starts for {@link MaterialStartsTest}, each in a loader of its own over one server
 * directory. Public so that {@link FreshLoader} can call it.
 */
@SuppressWarnings("deprecation")
public final class MaterialStarts {

    /** Which mods a start has, and what goes wrong in it. */
    public static final String BOTH = "both";

    public static final String ONE = "one";
    public static final String NONE = "none";
    public static final String UNREADABLE_REGISTRY = "unreadable-registry";
    public static final String TOO_EARLY = "too-early";

    private static final List<String> FIRST = List.of("alpha:wrench", "alpha:plain");
    private static final List<String> SECOND = List.of("beta:gear");

    private MaterialStarts() {}

    /**
     * Starts a server with the mods of {@code mode}, loads {@code in} (when it exists), checks
     * every item's key and data, and saves them to {@code out}. Without {@code in} it makes them.
     */
    public static void start(String mode, Path server, String in, String out) throws Exception {
        FakeBridge bridge = new FakeBridge();
        List<String> installed = new ArrayList<>();
        if (!mode.equals(NONE)) {
            installed.addAll(SECOND);
        }
        if (mode.equals(BOTH) || mode.equals(UNREADABLE_REGISTRY) || mode.equals(TOO_EARLY)) {
            installed.addAll(FIRST);
        }
        installed.forEach(key -> bridge.items.add(key, 16, 100, null));
        // FakeItems has mod:widget built in; these starts are about their own mods only.
        List<String> keys =
                new ArrayList<>(bridge.items.keys(dev.brms.eris.bridge.ItemBridge.ITEMS));
        keys.remove(FakeItems.MODDED);
        if (mode.equals(TOO_EARLY)) {
            assertThat(Material.values()).isNotEmpty();
        }
        EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();
        ModdedMaterials.publish(
                id -> {
                    if (mode.equals(UNREADABLE_REGISTRY)) {
                        throw new IllegalStateException("no registry");
                    }
                    return id.equals("minecraft:item") ? keys : List.of();
                },
                bridge.items::item,
                server,
                log);
        ModdedMaterials.initialise();
        Path plugins = Files.createDirectories(server.resolve("plugins"));
        PaperBinding binding =
                new PaperBinding(
                        bridge,
                        MaterialStarts.class.getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
        try {
            boolean constants = !mode.equals(UNREADABLE_REGISTRY) && !mode.equals(TOO_EARLY);
            assertThat(log.at(System.Logger.Level.ERROR)).hasSize(constants ? 0 : 1);
            ErisServer eris = (ErisServer) Bukkit.getServer();
            YamlConfiguration saved = new YamlConfiguration();
            if (in == null) {
                make(eris, saved);
            } else {
                saved.loadFromString(Files.readString(plugins.resolve(in), StandardCharsets.UTF_8));
            }
            for (String name : saved.getKeys(false)) {
                ItemStack stack = saved.getItemStack(name);
                assertThat(stack).as(name).isNotNull();
                String key = name.startsWith("gear") ? "beta:gear" : "alpha:" + name.split("-")[0];
                ItemSnapshot snapshot = eris.items().snapshotOf(stack);
                assertThat(snapshot.typeKey()).as(name).isEqualTo(key);
                assertThat(stack.getAmount()).as(name).isEqualTo(2);
                if (name.endsWith("-named")) {
                    assertThat(stack.getItemMeta().getDisplayName()).isEqualTo("Mine");
                }
                boolean live = constants && installed.contains(key);
                assertThat(stack.getType())
                        .as(name)
                        .isSameAs(
                                live
                                        ? Material.getMaterial(constantOf(key))
                                        : Material.STRUCTURE_VOID);
                // What a plugin's next save writes, from the stack and from a copy of it.
                saved.set(name, stack.clone());
            }
            assertThat(saved.getKeys(false)).hasSize(6);
            String text = saved.saveToString();
            Files.writeString(plugins.resolve(out), text, StandardCharsets.UTF_8);
        } finally {
            binding.close();
        }
    }

    private static String constantOf(String key) {
        return key.toUpperCase(java.util.Locale.ROOT).replace(':', '_');
    }

    /** Each item as the binding's own stack and as Bukkit's, with and without meta. */
    private static void make(ErisServer server, YamlConfiguration saved) {
        for (String path : List.of("wrench", "plain")) {
            String key = "alpha:" + path;
            Material constant = Material.getMaterial(constantOf(key));
            assertThat(constant).isNotNull();
            saved.set(path + "-own", server.items().stack(ItemSnapshot.of(key, 2)));
            saved.set(path + "-bukkit", new ItemStack(constant, 2));
        }
        ItemStack named = new ItemStack(Material.getMaterial("ALPHA_WRENCH"), 2);
        ItemMeta meta = named.getItemMeta();
        meta.setDisplayName("Mine");
        named.setItemMeta(meta);
        saved.set("wrench-named", named);
        saved.set("gear", new ItemStack(Material.getMaterial("BETA_GEAR"), 2));
    }

    /**
     * The {@code MaterialTags} sets of a start with the given mod keys, one {@code name=members}
     * line each, and the constants of the enum at the end.
     */
    public static List<String> tagSets(Path server, List<String> modKeys) throws Exception {
        FakeBridge bridge = new FakeBridge();
        bridge.items.tags.put("minecraft:wool", List.of("minecraft:white_wool"));
        bridge.items.tags.put("minecraft:wool_carpets", List.of("minecraft:white_carpet"));
        bridge.items.tags.put(
                "minecraft:planks", List.of("minecraft:oak_planks", "examplemod:maple_planks"));
        List<String> items = new ArrayList<>(List.of("minecraft:stone"));
        items.addAll(modKeys);
        modKeys.forEach(key -> bridge.items.add(key, 64, 0, null));
        // Mod blocks: one with an item of the same key, one without any item.
        List<String> blocks =
                modKeys.contains("farmersdelight:wild_potatoes")
                        ? List.of("modb:ore", "modb:goo")
                        : List.of();
        if (!blocks.isEmpty()) {
            bridge.blocks.add("modb:ore", Map.of(), false, true, true, false, "modb:ore");
            bridge.blocks.add("modb:goo", Map.of(), false, false, false, false, null);
            bridge.items.add("modb:ore", 64, 0, "modb:ore");
            items.add("modb:ore");
        }
        EnumFixtures.RecordingLogger log = new EnumFixtures.RecordingLogger();
        ModdedMaterials.publish(
                id -> id.equals("minecraft:item") ? items : blocks,
                bridge.items::item,
                server,
                log);
        ModdedMaterials.initialise();
        PaperBinding binding =
                new PaperBinding(
                        bridge,
                        MaterialStarts.class.getClassLoader(),
                        Files.createDirectories(server.resolve("plugins")),
                        System.getLogger("eris-test"));
        binding.start();
        try {
            List<String> sets = new ArrayList<>();
            for (var field : com.destroystokyo.paper.MaterialTags.class.getFields()) {
                var tag = (com.destroystokyo.paper.MaterialSetTag) field.get(null);
                sets.add(
                        field.getName()
                                + "="
                                + tag.getValues().stream().map(Material::name).sorted().toList());
            }
            sets.add("constants=" + Material.values().length);
            sets.add("errors=" + log.at(System.Logger.Level.ERROR));
            modded(modKeys, sets);
            return sets;
        } finally {
            binding.close();
        }
    }

    /** Facts a test asks of a start with mods, as further lines. */
    private static void modded(List<String> modKeys, List<String> facts) throws Exception {
        if (!modKeys.contains("farmersdelight:wild_potatoes")) {
            return;
        }
        Material potatoes = Material.getMaterial("FARMERSDELIGHT_WILD_POTATOES");
        var key = org.bukkit.NamespacedKey.fromString("eris:test");
        var byPredicate =
                new com.destroystokyo.paper.MaterialSetTag(
                        key, material -> material.name().endsWith("_POTATOES"));
        var byName = new com.destroystokyo.paper.MaterialSetTag(key).endsWith("POTATOES");
        facts.add("predicate-sees-mods=" + byPredicate.isTagged(potatoes));
        facts.add("pattern-sees-mods=" + byName.isTagged(potatoes));
        var planks =
                Bukkit.getTag(
                        org.bukkit.Tag.REGISTRY_BLOCKS,
                        org.bukkit.NamespacedKey.minecraft("planks"),
                        Material.class);
        facts.add("planks=" + planks.getValues().stream().map(Material::name).sorted().toList());
        facts.add("registry=" + (org.bukkit.Registry.MATERIAL.get(potatoes.getKey()) == potatoes));
        facts.add("isItem=" + potatoes.isItem());
        facts.add("isBlock=" + potatoes.isBlock());
        Material shulker = Material.getMaterial("MODX_SHULKER_BOX");
        facts.add("shulker-inventory=" + Containers.typeOf(shulker));
        var kind =
                Class.forName("dev.brms.eris.mc1211.paper.StateData$Kind")
                        .getDeclaredMethod("of", Material.class);
        kind.setAccessible(true);
        facts.add("sign-state=" + kind.invoke(null, Material.getMaterial("MODX_POST_SIGN")));
        for (String path : List.of("ore", "goo")) {
            blockFacts(path, facts);
        }
        facts.add("water-stack=" + stackOf(Material.WATER));
        facts.add("goo-stack=" + stackOf(Material.getMaterial("MODB_GOO")));
        Material door = Material.getMaterial("LEGACY_WOOD_DOOR", false);
        facts.add("legacy=" + Bukkit.getUnsafe().fromLegacy(door));
    }

    /** What a plugin reads and writes of one mod block. */
    private static void blockFacts(String path, List<String> facts) {
        Material type = Material.getMaterial("MODB_" + path.toUpperCase(java.util.Locale.ROOT));
        var block = Bukkit.getWorld("world").getBlockAt(5, 70, 5);
        block.setType(type);
        facts.add(
                path
                        + ": block="
                        + type.isBlock()
                        + " item="
                        + type.isItem()
                        + " data="
                        + type.createBlockData().getAsString()
                        + " placed="
                        + (block.getType() == type && block.getBlockData().getMaterial() == type)
                        + " registry="
                        + (org.bukkit.Registry.BLOCK.get(type.getKey()).asMaterial() == type));
        block.setType(Material.AIR);
    }

    /** What {@code new ItemStack(material)} gives, with the material's own name left out. */
    private static String stackOf(Material material) {
        try {
            ItemStack stack = new ItemStack(material);
            return (stack.getType() == material ? "same" : stack.getType().name())
                    + " x"
                    + stack.getAmount();
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    /** As many keys as a large pack, to prove the class still defines and initialises. */
    public static int large(Path server, int count) throws Exception {
        List<String> modKeys = IntStream.range(0, count).mapToObj(i -> "bulk:thing_" + i).toList();
        List<String> sets = tagSets(server, modKeys);
        assertThat(sets).contains("errors=[]");
        assertThat(Material.getMaterial("BULK_THING_" + (count - 1))).isNotNull();
        return Material.values().length;
    }
}
