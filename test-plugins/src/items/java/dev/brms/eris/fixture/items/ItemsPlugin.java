// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.items;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.Registry;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.InventoryView;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.plugin.java.JavaPlugin;

/**
 * Fixture (M3): when {@code ErisBot} joins it walks through materials, stacks, item metas, the item
 * factory, serialisation, registries, the player inventory, a custom inventory and its open and
 * close events, and a dropped item, and reports every observation as a console line {@code items:
 * ...}. Only vanilla content is used, because the Paper reference has no mods. Nothing printed
 * depends on a seed, a UUID, a time or a hash code.
 */
@SuppressWarnings("deprecation") // the legacy string API is what most plugins still call
public final class ItemsPlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";

    private static final Pattern TYPE = Pattern.compile("==: (.+)");

    private final InventoryHolder holder = () -> null;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("items: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(BOT)) {
            return;
        }
        player.sendMessage("items: welcome");
        step("materials", 10L, this::materials);
        step("stacks", 20L, this::stacks);
        step("factory", 30L, this::factory);
        step("registries", 40L, this::registries);
        step("inventory", 50L, () -> inventory(player));
        step("custom", 70L, () -> custom(player));
        step("drop", 90L, () -> drop(player));
        step("yaml", 100L, () -> yaml(player));
        Bukkit.getScheduler()
                .runTaskLater(this, () -> player.sendMessage("items: scenario done"), 110L);
    }

    /** A file {@code plugins/Items/skip-<step>} turns a step off to narrow a difference down. */
    private void step(String name, long delay, Runnable action) {
        if (new java.io.File(getDataFolder(), "skip-" + name).exists()) {
            return;
        }
        Bukkit.getScheduler().runTaskLater(this, action, delay);
    }

    private static String describe(ItemStack stack) {
        if (stack == null) {
            return "null";
        }
        return stack.getType() + "x" + stack.getAmount();
    }

    private void materials() {
        say(
                "material sword max="
                        + Material.DIAMOND_SWORD.getMaxStackSize()
                        + " durability="
                        + Material.DIAMOND_SWORD.getMaxDurability()
                        + " block="
                        + Material.DIAMOND_SWORD.isBlock()
                        + " item="
                        + Material.DIAMOND_SWORD.isItem());
        say(
                "material stone block="
                        + Material.STONE.isBlock()
                        + " key="
                        + Material.STONE.getKey()
                        + " air="
                        + Material.AIR.isAir()
                        + " pearl="
                        + Material.ENDER_PEARL.getMaxStackSize());
        say(
                "material lookup="
                        + Material.getMaterial("STONE")
                        + " "
                        + Material.matchMaterial("minecraft:dirt"));
    }

    private void stacks() {
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        ItemMeta meta = sword.getItemMeta();
        meta.setDisplayName("\u00a7aBlade");
        meta.setLore(List.of("first", "\u00a77second"));
        meta.addEnchant(Enchantment.SHARPNESS, 3, true);
        meta.addEnchant(Enchantment.UNBREAKING, 2, false);
        meta.setUnbreakable(true);
        meta.setCustomModelData(42);
        ((Damageable) meta).setDamage(10);
        sword.setItemMeta(meta);
        ItemMeta read = sword.getItemMeta();
        say(
                "stack "
                        + describe(sword)
                        + " name="
                        + read.getDisplayName()
                        + " lore="
                        + read.getLore());
        Map<String, Integer> enchants = new TreeMap<>();
        sword.getEnchantments().forEach((e, level) -> enchants.put(e.getKey().toString(), level));
        say(
                "stack enchants="
                        + enchants
                        + " unbreakable="
                        + read.isUnbreakable()
                        + " model="
                        + read.getCustomModelData()
                        + " damage="
                        + ((Damageable) read).getDamage()
                        + " hasMeta="
                        + sword.hasItemMeta());
        ItemStack a = new ItemStack(Material.DIAMOND, 3);
        ItemStack b = new ItemStack(Material.DIAMOND, 9);
        say(
                "stack compare similar="
                        + a.isSimilar(b)
                        + " equals="
                        + a.equals(b)
                        + " equalsSame="
                        + a.equals(new ItemStack(Material.DIAMOND, 3))
                        + " swordSimilar="
                        + sword.isSimilar(sword.clone()));
        a.setAmount(0);
        say(
                "stack zero="
                        + describe(a)
                        + " empty="
                        + a.isEmpty()
                        + " air="
                        + ItemStack.empty().getType());
        ItemStack copy = sword.clone();
        copy.removeEnchantment(Enchantment.SHARPNESS);
        say(
                "stack clone enchants="
                        + copy.getEnchantments().size()
                        + " original="
                        + sword.getEnchantments().size());
        ItemStack back = ItemStack.deserialize(sword.serialize());
        say(
                "stack serialize keys="
                        + new java.util.TreeSet<>(sword.serialize().keySet())
                        + " roundTrip="
                        + back.equals(sword)
                        + " bytes="
                        + ItemStack.deserializeBytes(sword.serializeAsBytes()).equals(sword));
    }

    private void factory() {
        ItemStack parsed =
                Bukkit.getItemFactory()
                        .createItemStack("minecraft:diamond_sword[minecraft:damage=5]");
        say(
                "factory parsed="
                        + describe(parsed)
                        + " damage="
                        + ((Damageable) parsed.getItemMeta()).getDamage());
        say("factory short=" + describe(Bukkit.getItemFactory().createItemStack("stick")));
        try {
            Bukkit.getItemFactory().createItemStack("minecraft:nonexistent_item");
            say("factory invalid=accepted");
        } catch (IllegalArgumentException e) {
            say("factory invalid=rejected");
        }
        say("factory meta air=" + Bukkit.getItemFactory().getItemMeta(Material.AIR));
    }

    private void registries() {
        say("registry material=" + Registry.MATERIAL.get(NamespacedKey.minecraft("diamond")));
        say(
                "registry enchantment="
                        + Registry.ENCHANTMENT
                                .get(NamespacedKey.minecraft("sharpness"))
                                .getMaxLevel()
                        + " by="
                        + Enchantment.getByKey(NamespacedKey.minecraft("mending")).getKey());
        say(
                "registry item max="
                        + Registry.ITEM
                                .get(NamespacedKey.minecraft("ender_pearl"))
                                .getMaxStackSize()
                        + " missing="
                        + Registry.ITEM.get(NamespacedKey.fromString("nothing:here")));
    }

    private void inventory(Player player) {
        PlayerInventory inventory = player.getInventory();
        inventory.clear();
        say(
                "inventory size="
                        + inventory.getSize()
                        + " contents="
                        + inventory.getContents().length
                        + " storage="
                        + inventory.getStorageContents().length
                        + " armor="
                        + inventory.getArmorContents().length
                        + " holder="
                        + (inventory.getHolder() == player));
        Map<Integer, ItemStack> left = inventory.addItem(new ItemStack(Material.DIAMOND, 70));
        say(
                "inventory add left="
                        + left.size()
                        + " slot0="
                        + describe(inventory.getItem(0))
                        + " slot1="
                        + describe(inventory.getItem(1))
                        + " slot2="
                        + describe(inventory.getItem(2)));
        inventory.addItem(new ItemStack(Material.ENDER_PEARL, 20));
        say(
                "inventory pearls slot2="
                        + describe(inventory.getItem(2))
                        + " slot3="
                        + describe(inventory.getItem(3))
                        + " firstEmpty="
                        + inventory.firstEmpty()
                        + " first="
                        + inventory.first(Material.DIAMOND));
        say(
                "inventory contains="
                        + inventory.contains(Material.DIAMOND, 70)
                        + " "
                        + inventory.contains(Material.DIAMOND, 71)
                        + " "
                        + inventory.containsAtLeast(new ItemStack(Material.ENDER_PEARL), 20));
        Map<Integer, ItemStack> missing =
                inventory.removeItem(new ItemStack(Material.DIAMOND, 100));
        say(
                "inventory remove missing="
                        + missing.size()
                        + " amount="
                        + (missing.isEmpty() ? 0 : missing.get(0).getAmount()));
        inventory.setHelmet(new ItemStack(Material.DIAMOND_SWORD));
        inventory.setItemInOffHand(new ItemStack(Material.STICK, 2));
        inventory.setHeldItemSlot(5);
        inventory.setItemInMainHand(new ItemStack(Material.STONE, 4));
        say(
                "inventory slots helmet="
                        + describe(inventory.getItem(39))
                        + " offhand="
                        + describe(inventory.getItem(40))
                        + " held="
                        + describe(inventory.getItem(5))
                        + " main="
                        + describe(inventory.getItemInMainHand())
                        + " slot="
                        + inventory.getHeldItemSlot());
        ItemStack mirror = inventory.getItem(5);
        mirror.setAmount(1);
        say("inventory mirror=" + describe(inventory.getItem(5)));
        List<String> armor = new ArrayList<>();
        for (ItemStack piece : inventory.getArmorContents()) {
            armor.add(piece == null ? "null" : piece.getType().name());
        }
        say("inventory armor=" + armor);
        ItemStack[] contents = inventory.getContents();
        say(
                "inventory empty slot="
                        + (contents[20] == null ? "null" : contents[20].getType().name()));
        inventory.clear();
        say("inventory cleared=" + inventory.isEmpty());
    }

    private void custom(Player player) {
        Inventory gui = Bukkit.createInventory(holder, 27, "Shop");
        gui.setItem(4, new ItemStack(Material.DIAMOND, 3));
        say(
                "custom size="
                        + gui.getSize()
                        + " type="
                        + gui.getType()
                        + " holder="
                        + (gui.getHolder() == holder)
                        + " item="
                        + describe(gui.getItem(4)));
        InventoryView view = player.openInventory(gui);
        say(
                "custom open title="
                        + view.getTitle()
                        + " top="
                        + (view.getTopInventory() == gui || view.getTopInventory().equals(gui))
                        + " viewers="
                        + gui.getViewers().size()
                        + " holder="
                        + (player.getOpenInventory().getTopInventory().getHolder() == holder));
        player.closeInventory();
        say("custom closed viewers=" + gui.getViewers().size());
        try {
            Bukkit.createInventory(null, 10);
            say("custom size10=accepted");
        } catch (IllegalArgumentException e) {
            say("custom size10=rejected");
        }
    }

    @EventHandler
    public void onOpen(InventoryOpenEvent event) {
        say(
                "InventoryOpenEvent title="
                        + event.getView().getTitle()
                        + " size="
                        + event.getInventory().getSize());
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getSize() == 27) {
            say("InventoryCloseEvent size=" + event.getInventory().getSize());
        }
    }

    private void drop(Player player) {
        Location at = player.getLocation();
        Item item = at.getWorld().dropItem(at, new ItemStack(Material.DIAMOND, 5));
        say(
                "drop item="
                        + describe(item.getItemStack())
                        + " delay>0="
                        + (item.getPickupDelay() > 0));
        item.setItemStack(new ItemStack(Material.STICK, 2));
        say("drop changed=" + describe(item.getItemStack()));
        item.remove();
    }

    /** A stack read from a slot, and the other objects plugins keep in their data files. */
    private void yaml(Player player) {
        ItemStack sword = new ItemStack(Material.DIAMOND_SWORD);
        ItemMeta meta = sword.getItemMeta();
        meta.setDisplayName("Blade");
        sword.setItemMeta(meta);
        PlayerInventory inventory = player.getInventory();
        inventory.setItem(10, sword);
        saved("slot", inventory.getItem(10));
        saved("clone", inventory.getItem(10).clone());
        saved("list", List.of(inventory.getItem(10), new ItemStack(Material.STICK, 3)));
        saved("meta", inventory.getItem(10).getItemMeta());
        inventory.clear();
        UUID id = UUID.fromString("00000000-0000-0000-0000-00000000abcd");
        saved("player", player);
        saved("offline", Bukkit.getOfflinePlayer(id));
        saved("profile", Bukkit.createProfile(id, "Notch"));
    }

    /** Saves a value to YAML text and loads it again, as a kit or shop plugin does. */
    private void saved(String label, Object value) {
        YamlConfiguration config = new YamlConfiguration();
        config.set("value", value);
        String text = config.saveToString();
        List<String> types = TYPE.matcher(text).results().map(r -> r.group(1)).toList();
        String loaded;
        try {
            YamlConfiguration back = new YamlConfiguration();
            back.loadFromString(text);
            Object read = value instanceof List<?> ? back.getList("value") : back.get("value");
            loaded = "equals=" + value.equals(read);
        } catch (InvalidConfigurationException e) {
            loaded = "failed";
        }
        say("yaml " + label + " types=" + types + " " + loaded);
    }
}
