// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.savedmeta;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.FireworkEffect;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.configuration.ConfigurationSection;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;

/**
 * Saves items in {@code plugins/SavedMeta/<file>.yml} and loads such files again, so that a file
 * written by one server can be read by another. {@code show <n>} puts the n-th loaded item in the
 * chest at 0 100 0, where the harness reads its components with {@code data get}.
 */
@SuppressWarnings("deprecation")
public final class SavedMetaPlugin extends JavaPlugin {

    /** Paper only: the items are built from the game's own item syntax. */
    private static final String[][] SPECS = {
        {
            "sword",
            "diamond_sword[custom_name='{\"text\":\"Blade\",\"color\":\"red\"}',"
                    + "lore=['\"one\"','{\"text\":\"two\",\"italic\":false}'],"
                    + "enchantments={levels:{\"minecraft:sharpness\":5,\"minecraft:unbreaking\":3}},"
                    + "damage=7,repair_cost=3,unbreakable={},custom_model_data=42]"
        },
        {
            "hidden",
            "diamond_sword[attribute_modifiers={modifiers:[{type:\"minecraft:generic.attack_damage\","
                    + "id:\"minecraft:x\",amount:3.5d,operation:\"add_value\",slot:\"mainhand\"},"
                    + "{type:\"minecraft:generic.movement_speed\",id:\"eris:y\",amount:0.5d,"
                    + "operation:\"add_multiplied_total\"}],show_in_tooltip:false},"
                    + "enchantments={levels:{\"minecraft:mending\":1},show_in_tooltip:false},"
                    + "unbreakable={show_in_tooltip:false},hide_additional_tooltip={}]"
        },
        {
            "misc",
            "stone[item_name='\"Named\"',hide_tooltip={},enchantment_glint_override=true,"
                    + "fire_resistant={},max_stack_size=16,rarity=\"epic\"]"
        },
        {"durable", "stick[max_damage=100,damage=5,max_stack_size=1]"},
        {
            "food",
            "apple[food={nutrition:3,saturation:2.5f,can_always_eat:true,eat_seconds:1.2f,"
                    + "using_converts_to:{id:\"minecraft:bowl\",count:1},effects:[{effect:{id:\"minecraft:speed\","
                    + "duration:100},probability:0.5f}]}]"
        },
        {
            "tool",
            "diamond_pickaxe[tool={default_mining_speed:2.0f,damage_per_block:2,"
                    + "rules:[{blocks:\"#minecraft:mineable/pickaxe\",speed:8.0f,correct_for_drops:true},"
                    + "{blocks:[\"minecraft:stone\",\"minecraft:dirt\"],speed:1.0f}]}]"
        },
        {
            "jukebox",
            "music_disc_13[jukebox_playable={song:\"minecraft:pigstep\",show_in_tooltip:false}]"
        },
        {
            "trim",
            "diamond_chestplate[trim={material:\"minecraft:gold\",pattern:\"minecraft:coast\","
                    + "show_in_tooltip:false}]"
        },
        {
            "leather",
            "leather_chestplate[dyed_color={rgb:255,show_in_tooltip:false},"
                    + "trim={material:\"minecraft:iron\",pattern:\"minecraft:wild\"}]"
        },
        {"horse", "leather_horse_armor[dyed_color={rgb:65280}]"},
        {
            "potion",
            "potion[potion_contents={potion:\"minecraft:strong_swiftness\",custom_color:123,"
                    + "custom_effects:[{id:\"minecraft:jump_boost\",duration:200,amplifier:1b,ambient:true,"
                    + "show_particles:false,show_icon:true}]}]"
        },
        {"arrow", "tipped_arrow[potion_contents={potion:\"minecraft:poison\"}]"},
        {
            "rocket",
            "firework_rocket[fireworks={flight_duration:2b,explosions:[{shape:\"star\","
                    + "colors:[255],fade_colors:[1],has_trail:true,has_twinkle:true}]}]"
        },
        {"charge", "firework_star[firework_explosion={shape:\"creeper\",colors:[16711680,255]}]"},
        {"writable", "writable_book[writable_book_content={pages:[\"a\",\"b\"]}]"},
        {
            "written",
            "written_book[written_book_content={title:\"T\",author:\"A\",generation:1,resolved:true,"
                    + "pages:['\"p1\"','{\"text\":\"p2\",\"bold\":true}']}]"
        },
        {
            "head",
            "player_head[profile={name:\"Steve\",id:[I;1,2,3,4],properties:[{name:\"textures\","
                    + "value:\"eyJ0ZXh0dXJlcyI6e319\"}]},note_block_sound=\"minecraft:entity.pig.ambient\"]"
        },
        {
            "stored",
            "enchanted_book[stored_enchantments={levels:{\"minecraft:mending\":1,"
                    + "\"minecraft:sharpness\":10}}]"
        },
        {
            "banner",
            "white_banner[banner_patterns=[{pattern:\"minecraft:creeper\",color:\"blue\"},"
                    + "{pattern:\"minecraft:stripe_top\",color:\"red\"}]]"
        },
        {
            "shield",
            "shield[base_color=\"red\",banner_patterns=[{pattern:\"minecraft:creeper\",color:\"blue\"}]]"
        },
        {"map", "filled_map[map_id=5,map_color=255]"},
        {
            "crossbow",
            "crossbow[charged_projectiles=[{id:\"minecraft:arrow\",count:1},"
                    + "{id:\"minecraft:firework_rocket\",count:1,components:{\"minecraft:custom_name\":'\"loaded\"'}}]]"
        },
        {
            "bundle",
            "bundle[bundle_contents=[{id:\"minecraft:stone\",count:4},{id:\"minecraft:diamond_sword\","
                    + "count:1,components:{\"minecraft:custom_name\":'\"in bundle\"',\"minecraft:damage\":3}}]]"
        },
        {
            "shulker",
            "shulker_box[container=[{slot:0,item:{id:\"minecraft:diamond\",count:3}},"
                    + "{slot:5,item:{id:\"minecraft:diamond_sword\",count:1,components:{\"minecraft:damage\":3}}}],"
                    + "lock=\"k\"]"
        },
        {"chest", "chest[block_entity_data={id:\"minecraft:chest\",CustomName:'\"x\"'}]"},
        {
            "spawner",
            "spawner[block_entity_data={id:\"minecraft:mob_spawner\",SpawnData:{entity:{id:\"minecraft:pig\"}}}]"
        },
        {"horn", "goat_horn[instrument=\"minecraft:ponder_goat_horn\"]"},
        {"ominous", "ominous_bottle[ominous_bottle_amplifier=3]"},
        {
            "stew",
            "suspicious_stew[suspicious_stew_effects=[{id:\"minecraft:speed\",duration:100}]]"
        },
        {"knowledge", "knowledge_book[recipes=[\"minecraft:stick\"]]"},
        {"fish", "tropical_fish_bucket[bucket_entity_data={BucketVariantTag:12}]"},
        {"axolotl", "axolotl_bucket[bucket_entity_data={Variant:2}]"},
        {
            "compass",
            "compass[lodestone_tracker={target:{pos:[I;1,2,3],dimension:\"minecraft:overworld\"},tracked:false}]"
        },
        {"stand", "armor_stand[entity_data={id:\"minecraft:armor_stand\",Invisible:1b,Small:1b}]"},
        {"egg", "pig_spawn_egg[entity_data={id:\"minecraft:pig\",CustomName:'\"p\"'}]"},
        {"frame", "item_frame[entity_data={id:\"minecraft:item_frame\",Invisible:1b}]"},
        {
            "custom",
            "paper[custom_data={foo:1,bar:{baz:\"x\",list:[1L,2L]},\"PublicBukkitValues\":{\"plugin:k\":1}}]"
        },
        {"removed", "diamond_sword[!attribute_modifiers,!repair_cost]"},
        {
            "adventure",
            "stone[can_break={predicates:[{blocks:\"minecraft:stone\"}]},"
                    + "can_place_on={predicates:[{blocks:\"minecraft:dirt\"}],show_in_tooltip:false}]"
        },
        {"state", "oak_slab[block_state={type:\"top\"}]"},
        {
            "bees",
            "bee_nest[bees=[{entity_data:{id:\"minecraft:bee\"},ticks_in_hive:1,min_ticks_in_hive:2}]]"
        },
        {"plain", "stone"},
    };

    private final List<String> loaded = new ArrayList<>();
    private final List<ItemStack> loadedItems = new ArrayList<>();

    @Override
    public void onEnable() {
        getLogger().info("savedmeta: enabled");
    }

    @Override
    public boolean onCommand(CommandSender sender, Command command, String label, String[] args) {
        try {
            switch (args[0]) {
                case "save" -> save(args[1], paperItems());
                case "native" -> save(args[1], nativeItems());
                case "load" -> load(args[1]);
                case "resave" -> resave(args[1]);
                case "materials" -> materials();
                case "bytes" -> bytes(args[1]);
                case "show" -> show(Integer.parseInt(args[1]));
                default -> throw new IllegalArgumentException(args[0]);
            }
        } catch (IOException | RuntimeException e) {
            getLogger().log(java.util.logging.Level.WARNING, "savedmeta: failed " + args[0], e);
        }
        return true;
    }

    private List<ItemStack> nativeItems() {
        List<ItemStack> items = new ArrayList<>();
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD, 1);
        ItemMeta meta = sword.getItemMeta();
        meta.setDisplayName("§cNative");
        meta.setLore(List.of("first", "§lsecond"));
        meta.addEnchant(Enchantment.SHARPNESS, 7, true);
        meta.setUnbreakable(true);
        meta.setCustomModelData(9);
        meta.addItemFlags(ItemFlag.HIDE_ENCHANTS, ItemFlag.HIDE_UNBREAKABLE);
        ((Damageable) meta).setDamage(11);
        PersistentDataContainer data = meta.getPersistentDataContainer();
        data.set(key("int"), PersistentDataType.INTEGER, 5);
        data.set(key("long"), PersistentDataType.LONG, 5L);
        data.set(key("double"), PersistentDataType.DOUBLE, 2.5);
        data.set(key("string"), PersistentDataType.STRING, "a \"quoted\" line");
        data.set(key("bytes"), PersistentDataType.BYTE_ARRAY, new byte[] {1, -2});
        data.set(key("ints"), PersistentDataType.INTEGER_ARRAY, new int[] {3});
        data.set(key("longs"), PersistentDataType.LONG_ARRAY, new long[] {4});
        data.set(key("list"), PersistentDataType.LIST.strings(), List.of("x", "y"));
        PersistentDataContainer nested = data.getAdapterContext().newPersistentDataContainer();
        nested.set(key("inner"), PersistentDataType.BYTE, (byte) 1);
        data.set(key("nested"), PersistentDataType.TAG_CONTAINER, nested);
        sword.setItemMeta(meta);
        items.add(sword);

        ItemStack boots = new ItemStack(Material.LEATHER_BOOTS);
        LeatherArmorMeta leather = (LeatherArmorMeta) boots.getItemMeta();
        leather.setColor(Color.fromRGB(10, 20, 30));
        boots.setItemMeta(leather);
        items.add(boots);

        ItemStack potion = new ItemStack(Material.SPLASH_POTION, 1);
        PotionMeta brew = (PotionMeta) potion.getItemMeta();
        brew.setBasePotionType(PotionType.HEALING);
        brew.setColor(Color.fromRGB(1, 2, 3));
        brew.addCustomEffect(
                new PotionEffect(PotionEffectType.SPEED, 100, 2, true, false, true), true);
        potion.setItemMeta(brew);
        items.add(potion);

        ItemStack book = new ItemStack(Material.WRITTEN_BOOK);
        BookMeta written = (BookMeta) book.getItemMeta();
        written.setTitle("Title");
        written.setAuthor("Author");
        written.setPages("§apage one", "two");
        book.setItemMeta(written);
        items.add(book);

        ItemStack stored = new ItemStack(Material.ENCHANTED_BOOK);
        EnchantmentStorageMeta storage = (EnchantmentStorageMeta) stored.getItemMeta();
        storage.addStoredEnchant(Enchantment.MENDING, 1, true);
        stored.setItemMeta(storage);
        items.add(stored);

        ItemStack rocket = new ItemStack(Material.FIREWORK_ROCKET, 3);
        FireworkMeta firework = (FireworkMeta) rocket.getItemMeta();
        firework.setPower(2);
        firework.addEffect(
                FireworkEffect.builder()
                        .with(FireworkEffect.Type.BURST)
                        .withColor(Color.RED, Color.BLUE)
                        .withFade(Color.WHITE)
                        .trail(true)
                        .build());
        rocket.setItemMeta(firework);
        items.add(rocket);
        return items;
    }

    private static NamespacedKey key(String name) {
        return new NamespacedKey("savedmeta", name);
    }

    private List<ItemStack> paperItems() {
        List<ItemStack> items = new ArrayList<>();
        for (String[] spec : SPECS) {
            items.add(Bukkit.getItemFactory().createItemStack("minecraft:" + spec[1]));
        }
        items.addAll(nativeItems());
        return items;
    }

    private String name(int index) {
        return index < SPECS.length ? SPECS[index][0] : "native" + (index - SPECS.length);
    }

    private void save(String file, List<ItemStack> items) throws IOException {
        boolean paper = items.size() > SPECS.length;
        YamlConfiguration yaml = new YamlConfiguration();
        YamlConfiguration bytes = new YamlConfiguration();
        for (int i = 0; i < items.size(); i++) {
            String name = paper ? name(i) : "native" + i;
            yaml.set("items." + name, items.get(i));
            bytes.set(
                    "items." + name,
                    Base64.getEncoder().encodeToString(items.get(i).serializeAsBytes()));
        }
        yaml.save(new File(getDataFolder(), file + ".yml"));
        bytes.save(new File(getDataFolder(), file + "-bytes.yml"));
        getLogger().info("savedmeta: saved " + file + " = " + items.size());
    }

    private void load(String file) {
        loaded.clear();
        loadedItems.clear();
        YamlConfiguration yaml =
                YamlConfiguration.loadConfiguration(new File(getDataFolder(), file + ".yml"));
        ConfigurationSection items = yaml.getConfigurationSection("items");
        if (items != null) {
            for (String name : items.getKeys(false)) {
                ItemStack item = items.getItemStack(name);
                loaded.add(name);
                loadedItems.add(item);
            }
        }
        getLogger().info("savedmeta: loaded " + file + " = " + String.join(",", loaded));
    }

    private void resave(String file) throws IOException {
        YamlConfiguration yaml = new YamlConfiguration();
        for (int i = 0; i < loaded.size(); i++) {
            yaml.set("items." + loaded.get(i), loadedItems.get(i));
        }
        yaml.save(new File(getDataFolder(), file + ".yml"));
        getLogger().info("savedmeta: resaved " + file + " = " + loaded.size());
    }

    /**
     * Old material names by the data version they were saved with: for each name one line with the
     * ranges of versions and what the server answers for them.
     */
    private void materials() {
        List<String> names =
                new ArrayList<>(
                        List.of(
                                "GRASS",
                                "SCUTE",
                                "GRASS_PATH",
                                "SIGN",
                                "WALL_SIGN",
                                "ROSE_RED",
                                "CACTUS_GREEN",
                                "DANDELION_YELLOW",
                                "ZOMBIE_PIGMAN_SPAWN_EGG",
                                "ARCHER_POTTERY_SHARD",
                                "PRIZE_POTTERY_SHARD",
                                "ARMS_UP_POTTERY_SHARD",
                                "SKULL_POTTERY_SHARD",
                                "MELON_SLICE",
                                "STONE",
                                "SHORT_GRASS",
                                "TURTLE_SCUTE",
                                "NOT_A_MATERIAL",
                                "STONE_SLAB",
                                "DIRT_PATH"));
        File extra = new File(getDataFolder(), "names.txt");
        if (extra.isFile()) {
            try {
                for (String line : java.nio.file.Files.readAllLines(extra.toPath())) {
                    names.add(line.strip().toUpperCase(java.util.Locale.ROOT));
                }
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
        int current = Bukkit.getUnsafe().getDataVersion();
        for (String name : names) {
            StringBuilder ranges = new StringBuilder();
            String last = null;
            int from = 1451;
            for (int version = 1451; version <= current + 1; version++) {
                String answer;
                if (version > current) {
                    answer = "end";
                } else {
                    Material found = Bukkit.getUnsafe().getMaterial(name, version);
                    answer = String.valueOf(found);
                }
                if (last != null && !answer.equals(last)) {
                    ranges.append(' ')
                            .append(from)
                            .append('-')
                            .append(version - 1)
                            .append(':')
                            .append(last);
                    from = version;
                }
                last = answer;
            }
            getLogger().info("savedmeta: material " + name + " =" + ranges);
        }
        try {
            Bukkit.getUnsafe().getMaterial("STONE", current + 1);
            getLogger().info("savedmeta: material newer = accepted");
        } catch (RuntimeException e) {
            getLogger().info("savedmeta: material newer = " + e.getClass().getSimpleName());
        }
    }

    /** Reads the items of {@code <file>-bytes.yml} with deserializeBytes, as loaded items. */
    private void bytes(String file) {
        loaded.clear();
        loadedItems.clear();
        YamlConfiguration yaml =
                YamlConfiguration.loadConfiguration(new File(getDataFolder(), file + "-bytes.yml"));
        ConfigurationSection items = yaml.getConfigurationSection("items");
        for (String name : items.getKeys(false)) {
            try {
                loadedItems.add(
                        ItemStack.deserializeBytes(
                                Base64.getDecoder().decode(items.getString(name))));
                loaded.add(name);
            } catch (RuntimeException e) {
                getLogger().warning("savedmeta: bytes " + name + " failed = " + e);
            }
        }
        getLogger().info("savedmeta: loaded " + file + " = " + String.join(",", loaded));
    }

    private void show(int index) {
        org.bukkit.block.Container chest =
                (org.bukkit.block.Container)
                        Bukkit.getWorlds().get(0).getBlockAt(0, 100, 0).getState();
        chest.getInventory().clear();
        chest.getInventory().setItem(0, loadedItems.get(index));
        getLogger().info("savedmeta: shown " + index + " " + loaded.get(index));
    }
}
