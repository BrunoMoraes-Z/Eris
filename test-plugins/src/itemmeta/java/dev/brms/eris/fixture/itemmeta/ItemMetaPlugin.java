// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.itemmeta;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.DyeColor;
import org.bukkit.FireworkEffect;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.inventory.meta.Damageable;
import org.bukkit.inventory.meta.EnchantmentStorageMeta;
import org.bukkit.inventory.meta.FireworkEffectMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.WritableBookMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.java.JavaPlugin;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.profile.PlayerTextures;

/**
 * Fixture (ADR-048): when {@code ErisBot} joins it walks through the meta subtypes and the item
 * persistent data container, printing one line per observation ({@code itemmeta: ...}), and shows
 * the stored NBT of the built items with the vanilla {@code data get} command. Nothing printed
 * depends on a time or a hash code.
 */
@SuppressWarnings({"deprecation", "removal"})
public final class ItemMetaPlugin extends JavaPlugin implements Listener {

    private static final String BOT = "ErisBot";
    private static final String SKIN =
            "http://textures.minecraft.net/texture/"
                    + "1a2b3c4d5e6f708192a3b4c5d6e7f8091a2b3c4d5e6f708192a3b4c5d6e7f809";
    private long delay = 10;

    @Override
    public void onEnable() {
        getServer().getPluginManager().registerEvents(this, this);
        say("enabled");
    }

    private void say(String text) {
        getServer().getConsoleSender().sendMessage("itemmeta: " + text);
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (!player.getName().equals(BOT)) {
            return;
        }
        player.sendMessage("itemmeta: welcome");
        step(this::types);
        step(this::pdc);
        step(this::books);
        step(this::potions);
        step(this::fireworks);
        step(this::crossbow);
        step(this::storedLeatherBanner);
        step(() -> skulls(player));
        step(this::probes);
        step(this::yaml);
        step(() -> preexisting(player));
        step(() -> lists(player));
        step(() -> nonFinite(player));
        step(() -> amplifiers(player));
        step(this::conflicts);
        step(this::horse);
        step(() -> noColour(player));
        step(this::shields);
        step(() -> bookFields(player));
        step(() -> namesAndOwners(player));
        step(this::retyped);
        step(() -> bytes(player));
        step(() -> blockStates(player));
        step(() -> sameType(player));
        for (Map.Entry<String, Supplier<ItemStack>> entry : stored().entrySet()) {
            step(() -> show(player, entry.getKey(), entry.getValue()));
        }
        Bukkit.getScheduler()
                .runTaskLater(
                        this, () -> player.sendMessage("itemmeta: scenario done"), delay + 10);
    }

    private void step(Runnable action) {
        Bukkit.getScheduler().runTaskLater(this, action, delay);
        delay += 5;
    }

    private void line(String label, Supplier<Object> value) {
        String result;
        try {
            result = String.valueOf(value.get());
        } catch (Throwable t) {
            result = "threw " + family(t);
        }
        say(label + " = " + result);
    }

    private static String family(Throwable t) {
        if (t instanceof IllegalArgumentException) {
            return "IllegalArgumentException";
        }
        if (t instanceof IndexOutOfBoundsException) {
            return "IndexOutOfBoundsException";
        }
        if (t instanceof IllegalStateException) {
            return "IllegalStateException";
        }
        if (t instanceof NullPointerException) {
            return "NullPointerException";
        }
        return t.getClass().getSimpleName();
    }

    private static <T extends ItemMeta> T meta(Material material, Class<T> type) {
        return type.cast(new ItemStack(material).getItemMeta());
    }

    // --- which meta an item has ------------------------------------------------------------

    private void types() {
        List<Class<?>> interfaces =
                List.of(
                        BookMeta.class,
                        WritableBookMeta.class,
                        PotionMeta.class,
                        FireworkMeta.class,
                        FireworkEffectMeta.class,
                        SkullMeta.class,
                        EnchantmentStorageMeta.class,
                        LeatherArmorMeta.class,
                        BannerMeta.class,
                        BlockStateMeta.class);
        Map<String, List<String>> groups = new TreeMap<>();
        for (Material material : Material.values()) {
            if (material.isLegacy() || !material.isItem() || material.isAir()) {
                continue;
            }
            ItemMeta meta = new ItemStack(material).getItemMeta();
            StringBuilder names = new StringBuilder();
            for (Class<?> type : interfaces) {
                if (type.isInstance(meta)) {
                    names.append(type.getSimpleName()).append('+');
                }
            }
            if (!names.isEmpty()) {
                groups.computeIfAbsent(names.toString(), k -> new ArrayList<>())
                        .add(material.name());
            }
        }
        groups.forEach((names, materials) -> {
            materials.sort(null);
            say("types " + names + " = " + materials);
        });
        say("types done = " + groups.size());
    }

    // --- persistent data container -----------------------------------------------------------

    private NamespacedKey key(String name) {
        return new NamespacedKey("fixture", name);
    }

    private void pdc() {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemMeta meta = stack.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        line("pdc empty", pdc::isEmpty);
        pdc.set(key("byte"), PersistentDataType.BYTE, (byte) 3);
        pdc.set(key("short"), PersistentDataType.SHORT, (short) 300);
        pdc.set(key("int"), PersistentDataType.INTEGER, 70000);
        pdc.set(key("long"), PersistentDataType.LONG, 1L << 40);
        pdc.set(key("float"), PersistentDataType.FLOAT, 1.5f);
        pdc.set(key("double"), PersistentDataType.DOUBLE, 2.25);
        pdc.set(key("string"), PersistentDataType.STRING, "a \"quoted\" 'text' \\ \u00a7a");
        pdc.set(key("bool"), PersistentDataType.BOOLEAN, true);
        pdc.set(key("bytes"), PersistentDataType.BYTE_ARRAY, new byte[] {1, -2});
        pdc.set(key("ints"), PersistentDataType.INTEGER_ARRAY, new int[] {3, -4});
        pdc.set(key("longs"), PersistentDataType.LONG_ARRAY, new long[] {5, -6});
        PersistentDataContainer inner = pdc.getAdapterContext().newPersistentDataContainer();
        inner.set(key("x"), PersistentDataType.INTEGER, 1);
        pdc.set(key("nested"), PersistentDataType.TAG_CONTAINER, inner);
        pdc.set(key("list"), PersistentDataType.LIST.strings(), List.of("one", "two"));
        pdc.set(
                key("containers"),
                PersistentDataType.TAG_CONTAINER_ARRAY,
                new PersistentDataContainer[] {inner});
        line(
                "pdc keys",
                () -> pdc.getKeys().stream().map(NamespacedKey::toString).sorted().toList());
        line("pdc int", () -> pdc.get(key("int"), PersistentDataType.INTEGER));
        line("pdc string", () -> pdc.get(key("string"), PersistentDataType.STRING));
        line("pdc bool", () -> pdc.get(key("bool"), PersistentDataType.BOOLEAN));
        line(
                "pdc ints",
                () -> Arrays.toString(pdc.get(key("ints"), PersistentDataType.INTEGER_ARRAY)));
        line("pdc list", () -> pdc.get(key("list"), PersistentDataType.LIST.strings()));
        line(
                "pdc nested",
                () ->
                        pdc.get(key("nested"), PersistentDataType.TAG_CONTAINER)
                                .get(key("x"), PersistentDataType.INTEGER));
        line("pdc has wrong type", () -> pdc.has(key("int"), PersistentDataType.STRING));
        line("pdc get wrong type", () -> pdc.get(key("int"), PersistentDataType.STRING));
        line("pdc get absent", () -> pdc.get(key("none"), PersistentDataType.STRING));
        line("pdc default", () -> pdc.getOrDefault(key("none"), PersistentDataType.STRING, "dflt"));
        line("pdc before apply", () -> stack.getItemMeta().getPersistentDataContainer().isEmpty());
        stack.setItemMeta(meta);
        line(
                "pdc after apply",
                () -> stack.getItemMeta().getPersistentDataContainer().getKeys().size());
        line("pdc view", () -> stack.getPersistentDataContainer().getKeys().size());
        ItemStack copy = stack.clone();
        line("pdc similar", () -> copy.isSimilar(stack));
        line(
                "pdc differs",
                () -> {
                    ItemMeta other = copy.getItemMeta();
                    other.getPersistentDataContainer()
                            .set(key("int"), PersistentDataType.INTEGER, 1);
                    copy.setItemMeta(other);
                    return copy.isSimilar(stack);
                });
        line("pdc meta equals", () -> stack.getItemMeta().equals(stack.getItemMeta()));
        line(
                "pdc remove all",
                () -> {
                    ItemStack plain = stack.clone();
                    ItemMeta m = plain.getItemMeta();
                    PersistentDataContainer c = m.getPersistentDataContainer();
                    c.getKeys().forEach(c::remove);
                    plain.setItemMeta(m);
                    return plain.hasItemMeta()
                            + " "
                            + plain.isSimilar(new ItemStack(Material.PAPER));
                });
        line(
                "pdc bytes",
                () -> {
                    PersistentDataContainer one =
                            pdc.getAdapterContext().newPersistentDataContainer();
                    one.set(key("n"), PersistentDataType.INTEGER, 7);
                    try {
                        byte[] bytes = one.serializeToBytes();
                        PersistentDataContainer back =
                                pdc.getAdapterContext().newPersistentDataContainer();
                        back.readFromBytes(bytes);
                        return java.util.HexFormat.of().formatHex(bytes)
                                + " "
                                + back.get(key("n"), PersistentDataType.INTEGER);
                    } catch (java.io.IOException e) {
                        throw new IllegalStateException(e);
                    }
                });
    }

    // --- books ---------------------------------------------------------------------------------

    private static String plain(Component component) {
        return component == null
                ? "null"
                : PlainTextComponentSerializer.plainText().serialize(component);
    }

    private void books() {
        BookMeta book = meta(Material.WRITTEN_BOOK, BookMeta.class);
        line(
                "book empty",
                () ->
                        book.hasTitle()
                                + " "
                                + book.hasAuthor()
                                + " "
                                + book.hasPages()
                                + " "
                                + book.hasGeneration()
                                + " "
                                + book.getTitle()
                                + " "
                                + book.getAuthor()
                                + " "
                                + book.getGeneration()
                                + " "
                                + book.getPages()
                                + " "
                                + book.getPageCount());
        line("book set title", () -> book.setTitle("Title"));
        line("book long title", () -> book.setTitle("x".repeat(33)) + " " + book.getTitle());
        book.setAuthor("Author");
        book.setGeneration(BookMeta.Generation.COPY_OF_ORIGINAL);
        book.addPage("\u00a7cred", "plain");
        book.addPages(Component.text("component"));
        line(
                "book read",
                () ->
                        book.getTitle()
                                + " "
                                + book.getAuthor()
                                + " "
                                + book.getGeneration()
                                + " "
                                + book.getPages()
                                + " "
                                + book.getPageCount()
                                + " "
                                + plain(book.page(3))
                                + " "
                                + book.getPage(1)
                                + " "
                                + plain(book.title())
                                + " "
                                + plain(book.author()));
        book.setPage(2, "changed");
        line("book set page", book::getPages);
        line("book page zero", () -> book.getPage(0));
        line("book page past", () -> book.getPage(9));
        line(
                "book set page past",
                () -> {
                    book.setPage(9, "x");
                    return "ok";
                });
        line(
                "book many",
                () -> {
                    BookMeta many = meta(Material.WRITTEN_BOOK, BookMeta.class);
                    for (int i = 0; i < 101; i++) {
                        many.addPage("p" + i);
                    }
                    return many.getPageCount();
                });
        line(
                "book setPages empty",
                () -> {
                    BookMeta b = meta(Material.WRITTEN_BOOK, BookMeta.class);
                    b.setPages("a", "b");
                    b.setPages(List.of());
                    return b.hasPages() + " " + b.getPageCount();
                });

        ItemStack writable = new ItemStack(Material.WRITABLE_BOOK);
        BookMeta draft = (BookMeta) writable.getItemMeta();
        line(
                "writable title",
                () -> draft.setTitle("T") + " " + draft.hasTitle() + " " + draft.getTitle());
        draft.addPage("first", "x".repeat(2000));
        line("writable pages", () -> draft.getPageCount() + " " + draft.getPage(2).length());
        line(
                "writable applied",
                () -> {
                    writable.setItemMeta(draft);
                    return ((BookMeta) writable.getItemMeta()).getPage(1);
                });
        line(
                "writable to written",
                () -> {
                    ItemStack signed = new ItemStack(Material.WRITTEN_BOOK);
                    BookMeta m = (BookMeta) writable.getItemMeta();
                    m.setTitle("Signed");
                    m.setAuthor("Bot");
                    signed.setItemMeta(m);
                    BookMeta r = (BookMeta) signed.getItemMeta();
                    return r.getTitle()
                            + " "
                            + r.getAuthor()
                            + " "
                            + r.getPageCount()
                            + " "
                            + r.getPage(1);
                });
        line(
                "written to writable",
                () -> {
                    ItemStack signed = new ItemStack(Material.WRITTEN_BOOK);
                    BookMeta m = (BookMeta) signed.getItemMeta();
                    m.addPage("kept");
                    signed.setItemMeta(m);
                    ItemStack back = new ItemStack(Material.WRITABLE_BOOK);
                    back.setItemMeta(signed.getItemMeta());
                    return ((BookMeta) back.getItemMeta()).getPages();
                });
    }

    // --- potions -------------------------------------------------------------------------------

    private static String describe(PotionEffect effect) {
        return effect.getType().getKey().getKey()
                + ":"
                + effect.getDuration()
                + ":"
                + effect.getAmplifier()
                + ":"
                + effect.isAmbient()
                + ":"
                + effect.hasParticles()
                + ":"
                + effect.hasIcon();
    }

    private static List<String> effects(PotionMeta meta) {
        return meta.getCustomEffects().stream().map(ItemMetaPlugin::describe).toList();
    }

    private void potions() {
        PotionMeta potion = meta(Material.POTION, PotionMeta.class);
        line(
                "potion empty",
                () ->
                        potion.hasBasePotionType()
                                + " "
                                + potion.getBasePotionType()
                                + " "
                                + potion.hasColor()
                                + " "
                                + potion.hasCustomEffects()
                                + " "
                                + potion.getCustomEffects());
        line("potion color none", potion::getColor);
        potion.setBasePotionType(PotionType.LONG_SWIFTNESS);
        line(
                "potion base",
                () ->
                        potion.getBasePotionType()
                                + " "
                                + potion.getBasePotionData().getType()
                                + " "
                                + potion.getBasePotionData().isExtended());
        potion.setColor(Color.fromRGB(0x123456));
        line("potion color", () -> potion.hasColor() + " " + potion.getColor().asRGB());
        line(
                "potion add",
                () ->
                        potion.addCustomEffect(
                                new PotionEffect(PotionEffectType.SPEED, 100, 1), false));
        line(
                "potion add again",
                () ->
                        potion.addCustomEffect(
                                new PotionEffect(PotionEffectType.SPEED, 200, 1), false));
        line(
                "potion add same",
                () ->
                        potion.addCustomEffect(
                                new PotionEffect(PotionEffectType.SPEED, 100, 1), true));
        line(
                "potion add over",
                () ->
                        potion.addCustomEffect(
                                new PotionEffect(PotionEffectType.SPEED, 200, 2), true));
        potion.addCustomEffect(
                new PotionEffect(PotionEffectType.POISON, 40, 0, true, false, false), true);
        line("potion effects", () -> effects(potion));
        line(
                "potion main",
                () -> potion.setMainEffect(PotionEffectType.POISON) + " " + effects(potion));
        line("potion main again", () -> potion.setMainEffect(PotionEffectType.POISON));
        line("potion has", () -> potion.hasCustomEffect(PotionEffectType.SPEED));
        line(
                "potion remove",
                () ->
                        potion.removeCustomEffect(PotionEffectType.SPEED)
                                + " "
                                + potion.removeCustomEffect(PotionEffectType.SPEED)
                                + " "
                                + effects(potion));
        line("potion clear", () -> potion.clearCustomEffects() + " " + potion.clearCustomEffects());
        line(
                "potion unset",
                () -> {
                    potion.setBasePotionType(null);
                    potion.setColor(null);
                    return potion.hasBasePotionType() + " " + potion.hasColor();
                });
        potionTypes();
    }

    /** What the API says about every potion type. */
    private void potionTypes() {
        line("potion types", () -> Arrays.toString(PotionType.values()));
        for (PotionType type : PotionType.values()) {
            line(
                    "potion type " + type.name(),
                    () ->
                            type.getPotionEffects().stream().map(ItemMetaPlugin::describe).toList()
                                    + " type="
                                    + (type.getEffectType() == null
                                            ? null
                                            : type.getEffectType().getKey())
                                    + " instant="
                                    + type.isInstant()
                                    + " upgradeable="
                                    + type.isUpgradeable()
                                    + " extendable="
                                    + type.isExtendable()
                                    + " max="
                                    + type.getMaxLevel());
        }
    }

    // --- fireworks -----------------------------------------------------------------------------

    private static String describe(FireworkEffect effect) {
        return effect.getType()
                + " "
                + effect.getColors().stream().map(Color::asRGB).toList()
                + " "
                + effect.getFadeColors().stream().map(Color::asRGB).toList()
                + " "
                + effect.hasTrail()
                + " "
                + effect.hasFlicker();
    }

    private static FireworkEffect effect(FireworkEffect.Type type) {
        return FireworkEffect.builder()
                .with(type)
                .withColor(Color.RED, Color.BLUE)
                .withFade(Color.WHITE)
                .withTrail()
                .build();
    }

    private void fireworks() {
        FireworkMeta rocket = meta(Material.FIREWORK_ROCKET, FireworkMeta.class);
        line(
                "firework empty",
                () ->
                        rocket.hasPower()
                                + " "
                                + rocket.getPower()
                                + " "
                                + rocket.hasEffects()
                                + " "
                                + rocket.getEffectsSize());
        line(
                "firework bad power",
                () -> {
                    rocket.setPower(200);
                    return "ok";
                });
        rocket.setPower(2);
        rocket.addEffect(effect(FireworkEffect.Type.BALL));
        rocket.addEffects(effect(FireworkEffect.Type.BURST), effect(FireworkEffect.Type.STAR));
        line(
                "firework read",
                () ->
                        rocket.hasPower()
                                + " "
                                + rocket.getPower()
                                + " "
                                + rocket.getEffectsSize()
                                + " "
                                + rocket.getEffects().stream()
                                        .map(ItemMetaPlugin::describe)
                                        .toList());
        rocket.removeEffect(1);
        line("firework removed", rocket::getEffectsSize);
        line(
                "firework remove past",
                () -> {
                    rocket.removeEffect(7);
                    return "ok";
                });
        line(
                "firework cleared",
                () -> {
                    rocket.clearEffects();
                    return rocket.hasEffects() + " " + rocket.getPower();
                });

        FireworkEffectMeta star = meta(Material.FIREWORK_STAR, FireworkEffectMeta.class);
        line("star empty", () -> star.hasEffect() + " " + star.getEffect());
        star.setEffect(effect(FireworkEffect.Type.CREEPER));
        line("star read", () -> star.hasEffect() + " " + describe(star.getEffect()));
        line(
                "star unset",
                () -> {
                    star.setEffect(null);
                    return star.hasEffect();
                });
    }

    // --- crossbow
    // ----------------------------------------------------------------------------------

    private static ItemStack loadedArrow() {
        ItemStack arrow = new ItemStack(Material.TIPPED_ARROW);
        arrow.editMeta(PotionMeta.class, m -> m.setBasePotionType(PotionType.POISON));
        return arrow;
    }

    private static String describeLoad(CrossbowMeta meta) {
        return meta.hasChargedProjectiles()
                + " "
                + meta.getChargedProjectiles().stream()
                        .map(i -> i.getType() + "x" + i.getAmount())
                        .toList();
    }

    private void crossbow() {
        CrossbowMeta meta = meta(Material.CROSSBOW, CrossbowMeta.class);
        line("crossbow empty", () -> describeLoad(meta));
        meta.addChargedProjectile(loadedArrow());
        meta.addChargedProjectile(new ItemStack(Material.FIREWORK_ROCKET));
        line("crossbow add", () -> describeLoad(meta));
        line(
                "crossbow other item",
                () -> {
                    CrossbowMeta other = meta(Material.CROSSBOW, CrossbowMeta.class);
                    other.addChargedProjectile(new ItemStack(Material.STONE, 3));
                    return describeLoad(other);
                });
        line(
                "crossbow add null",
                () -> {
                    meta.addChargedProjectile(null);
                    return "added";
                });
        line(
                "crossbow add air",
                () -> {
                    meta.addChargedProjectile(new ItemStack(Material.AIR));
                    return "added";
                });
        line(
                "crossbow set bad",
                () -> {
                    CrossbowMeta other = (CrossbowMeta) meta.clone();
                    try {
                        other.setChargedProjectiles(
                                Arrays.asList(new ItemStack(Material.ARROW), null));
                    } catch (IllegalArgumentException e) {
                        return "refused " + describeLoad(other);
                    }
                    return describeLoad(other);
                });
        line(
                "crossbow set null",
                () -> {
                    CrossbowMeta other = (CrossbowMeta) meta.clone();
                    other.setChargedProjectiles(null);
                    return describeLoad(other);
                });
        line(
                "crossbow set empty",
                () -> {
                    CrossbowMeta other = (CrossbowMeta) meta.clone();
                    other.setChargedProjectiles(List.of());
                    return describeLoad(other) + " " + other.equals(meta);
                });
        line(
                "crossbow applied",
                () -> {
                    ItemStack stack = new ItemStack(Material.CROSSBOW);
                    stack.setItemMeta(meta);
                    ItemStack bow = new ItemStack(Material.BOW);
                    bow.setItemMeta(meta);
                    return describeLoad((CrossbowMeta) stack.getItemMeta())
                            + " "
                            + stack.getItemMeta().equals(meta)
                            + " "
                            + (bow.getItemMeta() instanceof CrossbowMeta);
                });
    }

    // --- enchanted book, leather, banner, block state ------------------------------------------

    private void storedLeatherBanner() {
        EnchantmentStorageMeta stored = meta(Material.ENCHANTED_BOOK, EnchantmentStorageMeta.class);
        line("stored empty", () -> stored.hasStoredEnchants() + " " + stored.getStoredEnchants());
        line("stored add", () -> stored.addStoredEnchant(Enchantment.SHARPNESS, 3, false));
        line("stored add again", () -> stored.addStoredEnchant(Enchantment.SHARPNESS, 3, false));
        line("stored add high", () -> stored.addStoredEnchant(Enchantment.UNBREAKING, 9, false));
        line("stored add unsafe", () -> stored.addStoredEnchant(Enchantment.UNBREAKING, 9, true));
        line(
                "stored read",
                () ->
                        stored.hasStoredEnchant(Enchantment.SHARPNESS)
                                + " "
                                + stored.getStoredEnchantLevel(Enchantment.UNBREAKING)
                                + " "
                                + stored.hasEnchants()
                                + " "
                                + stored.getStoredEnchants().size());
        line(
                "stored remove",
                () ->
                        stored.removeStoredEnchant(Enchantment.SHARPNESS)
                                + " "
                                + stored.removeStoredEnchant(Enchantment.SHARPNESS));

        LeatherArmorMeta leather = meta(Material.LEATHER_BOOTS, LeatherArmorMeta.class);
        line("leather default", () -> leather.getColor().asRGB() + " " + leather.isDyed());
        leather.setColor(Color.fromRGB(0x00ff00));
        line("leather set", () -> leather.getColor().asRGB() + " " + leather.isDyed());
        leather.setColor(null);
        line("leather unset", () -> leather.getColor().asRGB() + " " + leather.isDyed());
        line("leather damageable", () -> leather instanceof Damageable);

        BannerMeta banner = meta(Material.WHITE_BANNER, BannerMeta.class);
        line("banner empty", () -> banner.numberOfPatterns() + " " + banner.getPatterns());
        banner.addPattern(new Pattern(DyeColor.RED, PatternType.CREEPER));
        banner.addPattern(new Pattern(DyeColor.LIGHT_GRAY, PatternType.STRIPE_TOP));
        line("banner read", () -> patterns(banner.getPatterns()) + " " + banner.numberOfPatterns());
        banner.setPattern(0, new Pattern(DyeColor.BLUE, PatternType.SKULL));
        line("banner set", () -> patterns(banner.getPatterns()));
        line(
                "banner remove",
                () -> banner.removePattern(0).getColor() + " " + banner.numberOfPatterns());
        line("banner past", () -> banner.getPattern(5));
        line(
                "banner clear",
                () -> {
                    banner.setPatterns(List.of());
                    return banner.numberOfPatterns();
                });

        for (Material material : List.of(Material.CHEST, Material.SHIELD, Material.SPAWNER)) {
            BlockStateMeta state = meta(material, BlockStateMeta.class);
            line("block state " + material, state::hasBlockState);
        }

        line(
                "factory applicable",
                () -> {
                    ItemMeta skull = new ItemStack(Material.PLAYER_HEAD).getItemMeta();
                    ItemMeta basic = new ItemStack(Material.STONE).getItemMeta();
                    return Bukkit.getItemFactory().isApplicable(skull, Material.STONE)
                            + " "
                            + Bukkit.getItemFactory().isApplicable(skull, Material.PLAYER_HEAD)
                            + " "
                            + Bukkit.getItemFactory().isApplicable(basic, Material.PLAYER_HEAD);
                });
        line(
                "factory as",
                () ->
                        (Bukkit.getItemFactory()
                                        .asMetaFor(
                                                new ItemStack(Material.STONE).getItemMeta(),
                                                Material.POTION)
                                instanceof PotionMeta));
        line(
                "across types",
                () -> {
                    ItemStack head = new ItemStack(Material.PLAYER_HEAD);
                    ItemStack leatherStack = new ItemStack(Material.LEATHER_HELMET);
                    LeatherArmorMeta dyed = (LeatherArmorMeta) leatherStack.getItemMeta();
                    dyed.setColor(Color.RED);
                    dyed.setDisplayName("kept");
                    head.setItemMeta(dyed);
                    return head.getItemMeta().getDisplayName()
                            + " "
                            + (head.getItemMeta() instanceof SkullMeta);
                });
        line(
                "editMeta",
                () -> {
                    ItemStack stack = new ItemStack(Material.LEATHER_CHESTPLATE);
                    boolean edited =
                            stack.editMeta(LeatherArmorMeta.class, m -> m.setColor(Color.BLUE));
                    boolean other = stack.editMeta(PotionMeta.class, m -> {});
                    return edited
                            + " "
                            + other
                            + " "
                            + ((LeatherArmorMeta) stack.getItemMeta()).getColor().asRGB();
                });
    }

    private static List<String> patterns(List<Pattern> patterns) {
        return patterns.stream()
                .map(p -> p.getColor() + ":" + p.getPattern().getKey().getKey())
                .toList();
    }

    // --- applying a meta to another item, limits and accepted values
    // ------------------------------

    private static String apply(ItemStack target, ItemMeta meta) {
        boolean applied = target.setItemMeta(meta);
        ItemMeta read = target.getItemMeta();
        return applied + " '" + read.getDisplayName() + "' " + target.hasItemMeta();
    }

    private static ItemMeta named(Material material) {
        ItemMeta meta = new ItemStack(material).getItemMeta();
        meta.setDisplayName("name");
        return meta;
    }

    private void probes() {
        line(
                "apply stone to head",
                () -> apply(new ItemStack(Material.PLAYER_HEAD), named(Material.STONE)));
        line(
                "apply head to stone",
                () -> apply(new ItemStack(Material.STONE), named(Material.PLAYER_HEAD)));
        line(
                "apply potion to splash",
                () -> apply(new ItemStack(Material.SPLASH_POTION), named(Material.POTION)));
        line(
                "apply helmet to stone",
                () -> apply(new ItemStack(Material.STONE), named(Material.LEATHER_HELMET)));
        line(
                "apply writable to written",
                () -> apply(new ItemStack(Material.WRITTEN_BOOK), named(Material.WRITABLE_BOOK)));
        line(
                "apply written to writable",
                () -> apply(new ItemStack(Material.WRITABLE_BOOK), named(Material.WRITTEN_BOOK)));
        line(
                "apply writable to stone",
                () -> apply(new ItemStack(Material.STONE), named(Material.WRITABLE_BOOK)));
        line(
                "apply chest to stone",
                () -> apply(new ItemStack(Material.STONE), named(Material.CHEST)));
        line(
                "cross book pages",
                () -> {
                    BookMeta draft = meta(Material.WRITABLE_BOOK, BookMeta.class);
                    draft.addPage("draft");
                    ItemStack signed = new ItemStack(Material.WRITTEN_BOOK);
                    boolean applied = signed.setItemMeta(draft);
                    return applied + " " + ((BookMeta) signed.getItemMeta()).getPages();
                });
        line(
                "cross book factory",
                () -> {
                    BookMeta draft = meta(Material.WRITABLE_BOOK, BookMeta.class);
                    draft.addPage("draft");
                    return ((BookMeta)
                                    Bukkit.getItemFactory().asMetaFor(draft, Material.WRITTEN_BOOK))
                            .getPages();
                });
        line(
                "writable generation",
                () -> {
                    BookMeta draft = meta(Material.WRITABLE_BOOK, BookMeta.class);
                    draft.setAuthor("a");
                    draft.setGeneration(BookMeta.Generation.TATTERED);
                    return draft.hasAuthor()
                            + " "
                            + draft.getAuthor()
                            + " "
                            + draft.hasGeneration()
                            + " "
                            + draft.getGeneration()
                            + " "
                            + plain(draft.title());
                });
        line(
                "written long page",
                () -> {
                    BookMeta book = meta(Material.WRITTEN_BOOK, BookMeta.class);
                    book.addPage("x".repeat(40000));
                    return book.getPageCount()
                            + " "
                            + (book.hasPages() ? book.getPage(1).length() : 0);
                });
        line(
                "writable many",
                () -> {
                    BookMeta book = meta(Material.WRITABLE_BOOK, BookMeta.class);
                    for (int i = 0; i < 101; i++) {
                        book.addPage("p");
                    }
                    return book.getPageCount();
                });
        for (int power : new int[] {-1, 127, 128, 255, 256}) {
            line(
                    "power " + power,
                    () -> {
                        FireworkMeta rocket = meta(Material.FIREWORK_ROCKET, FireworkMeta.class);
                        rocket.setPower(power);
                        return rocket.getPower();
                    });
        }
        line(
                "textures unset",
                () -> {
                    PlayerProfile profile =
                            Bukkit.createProfile(
                                    UUID.fromString("00000000-0000-4000-8000-000000000004"),
                                    "Live");
                    PlayerTextures textures = profile.getTextures();
                    textures.setSkin(url(SKIN));
                    SkullMeta head = meta(Material.PLAYER_HEAD, SkullMeta.class);
                    String live =
                            (profile.getTextures().getSkin() != null)
                                    + " "
                                    + profile.getProperties().size();
                    head.setPlayerProfile(profile);
                    return live + " " + (head.getPlayerProfile().getTextures().getSkin() != null);
                });
        for (String value :
                List.of(
                        "https://textures.minecraft.net/texture/abc",
                        "http://textures.minecraft.net/other/abc",
                        "http://sessionserver.mojang.com/texture/abc",
                        "ftp://textures.minecraft.net/texture/abc")) {
            line(
                    "skin url "
                            + value.substring(0, value.lastIndexOf('/'))
                                    .replace(':', ' ')
                                    .replace('/', ' '),
                    () -> {
                        PlayerProfile profile = fixedProfile();
                        profile.getTextures().setSkin(url(value));
                        return "accepted";
                    });
        }
    }

    // --- heads and profiles ----------------------------------------------------------------------

    private static PlayerProfile fixedProfile() {
        PlayerProfile profile =
                Bukkit.createProfile(
                        UUID.fromString("00000000-0000-4000-8000-000000000001"), "Fixed");
        profile.setProperty(
                new ProfileProperty(
                        "textures",
                        Base64.getEncoder()
                                .encodeToString(
                                        ("{\"textures\":{\"SKIN\":{\"url\":\"" + SKIN + "\"}}}")
                                                .getBytes(
                                                        java.nio.charset.StandardCharsets.UTF_8))));
        return profile;
    }

    private static String owner(SkullMeta meta) {
        return meta.hasOwner()
                + " "
                + meta.getOwner()
                + " "
                + (meta.getOwningPlayer() == null ? "null" : meta.getOwningPlayer().getName());
    }

    private void skulls(Player player) {
        SkullMeta empty = meta(Material.PLAYER_HEAD, SkullMeta.class);
        line(
                "skull empty",
                () ->
                        owner(empty)
                                + " "
                                + empty.getPlayerProfile()
                                + " "
                                + empty.getOwnerProfile());
        line("skull set online", () -> empty.setOwningPlayer(player) + " " + owner(empty));
        line(
                "skull online uuid",
                () -> player.getUniqueId().equals(empty.getOwningPlayer().getUniqueId()));
        line("skull set name", () -> empty.setOwner("Nobody_99") + " " + owner(empty));
        line("skull long name", () -> empty.setOwner("x".repeat(17)) + " " + empty.getOwner());
        line("skull unset", () -> empty.setOwner(null) + " " + owner(empty));
        line(
                "skull offline",
                () ->
                        empty.setOwningPlayer(
                                        Bukkit.getOfflinePlayer(
                                                UUID.fromString(
                                                        "00000000-0000-4000-8000-000000000002")))
                                + " "
                                + empty.hasOwner()
                                + " "
                                + empty.getOwner()
                                + " "
                                + empty.getOwningPlayer().getUniqueId());
        SkullMeta fixed = meta(Material.PLAYER_HEAD, SkullMeta.class);
        fixed.setPlayerProfile(fixedProfile());
        line(
                "skull profile",
                () ->
                        fixed.getOwner()
                                + " "
                                + fixed.getPlayerProfile().getName()
                                + " "
                                + fixed.getPlayerProfile().getId()
                                + " "
                                + fixed.getPlayerProfile().getTextures().getSkin());
        line(
                "skull sound",
                () -> {
                    fixed.setNoteBlockSound(NamespacedKey.minecraft("block.note_block.bass"));
                    return fixed.getNoteBlockSound();
                });
        line("textures", () -> textures());
        line(
                "textures bad url",
                () -> {
                    PlayerProfile profile = fixedProfile();
                    PlayerTextures textures = profile.getTextures();
                    textures.setSkin(url("http://example.com/skin.png"));
                    return textures.getSkin();
                });
    }

    private static java.net.URL url(String value) {
        try {
            return URI.create(value).toURL();
        } catch (java.net.MalformedURLException e) {
            throw new IllegalArgumentException(e);
        }
    }

    private static String textures() {
        PlayerProfile profile =
                Bukkit.createProfile(
                        UUID.fromString("00000000-0000-4000-8000-000000000003"), "Skinned");
        PlayerTextures textures = profile.getTextures();
        String before =
                textures.isEmpty() + " " + textures.getSkin() + " " + textures.getSkinModel();
        textures.setSkin(url(SKIN), PlayerTextures.SkinModel.SLIM);
        String live = profile.hasProperty("textures") + " ";
        profile.setTextures(textures);
        PlayerTextures read = profile.getTextures();
        String result =
                before
                        + " | "
                        + live
                        + read.isEmpty()
                        + " "
                        + read.getSkin()
                        + " "
                        + read.getSkinModel()
                        + " "
                        + read.isSigned()
                        + " "
                        + read.getCape();
        String value =
                profile.getProperties().stream()
                        .filter(p -> p.getName().equals("textures"))
                        .map(ProfileProperty::getValue)
                        .findFirst()
                        .orElse("");
        String json =
                new String(
                        Base64.getDecoder().decode(value), java.nio.charset.StandardCharsets.UTF_8);
        read.setSkin(null);
        profile.setTextures(read);
        return result
                + " | "
                + json.replaceAll("\"timestamp\"\\s*:\\s*\\d+", "\"timestamp\":T")
                        .replaceAll("\\s", "")
                + " | "
                + profile.hasProperty("textures");
    }

    // --- serialisation ---------------------------------------------------------------------------

    private void yaml() {
        for (Map.Entry<String, Supplier<ItemStack>> entry : stored().entrySet()) {
            line(
                    "yaml " + entry.getKey(),
                    () -> {
                        ItemStack stack = entry.getValue().get();
                        YamlConfiguration out = new YamlConfiguration();
                        out.set("item", stack);
                        YamlConfiguration in = new YamlConfiguration();
                        try {
                            in.loadFromString(out.saveToString());
                        } catch (InvalidConfigurationException e) {
                            throw new IllegalStateException(e);
                        }
                        ItemStack back = in.getItemStack("item");
                        return back.isSimilar(stack)
                                + " "
                                + (back.getItemMeta().getClass() == stack.getItemMeta().getClass());
                    });
        }
    }

    // --- the stored form -------------------------------------------------------------------------

    private Map<String, Supplier<ItemStack>> stored() {
        Map<String, Supplier<ItemStack>> items = new java.util.LinkedHashMap<>();
        items.put(
                "pdc",
                () -> {
                    ItemStack stack = new ItemStack(Material.PAPER);
                    stack.editMeta(m -> {
                        PersistentDataContainer pdc = m.getPersistentDataContainer();
                        pdc.set(key("int"), PersistentDataType.INTEGER, 7);
                        pdc.set(key("ints"), PersistentDataType.INTEGER_ARRAY, new int[] {1, 2});
                        pdc.set(key("list"), PersistentDataType.LIST.strings(), List.of("a"));
                        pdc.set(key("bool"), PersistentDataType.BOOLEAN, true);
                    });
                    return stack;
                });
        items.put(
                "written",
                () -> {
                    ItemStack stack = new ItemStack(Material.WRITTEN_BOOK);
                    stack.editMeta(
                            BookMeta.class,
                            m -> {
                                m.setTitle("Title");
                                m.setAuthor("Author");
                                m.setGeneration(BookMeta.Generation.COPY_OF_ORIGINAL);
                                m.addPages(
                                        Component.text("page ")
                                                .append(Component.text("red", NamedTextColor.RED)));
                            });
                    return stack;
                });
        items.put(
                "writable",
                () -> {
                    ItemStack stack = new ItemStack(Material.WRITABLE_BOOK);
                    stack.editMeta(BookMeta.class, m -> m.addPage("draft"));
                    return stack;
                });
        items.put(
                "potion",
                () -> {
                    ItemStack stack = new ItemStack(Material.POTION);
                    stack.editMeta(
                            PotionMeta.class,
                            m -> {
                                m.setBasePotionType(PotionType.SWIFTNESS);
                                m.setColor(Color.fromRGB(0x123456));
                                m.addCustomEffect(
                                        new PotionEffect(PotionEffectType.SPEED, 100, 1), true);
                                m.addCustomEffect(
                                        new PotionEffect(
                                                PotionEffectType.POISON, 40, 0, true, false, false),
                                        true);
                            });
                    return stack;
                });
        items.put(
                "rocket",
                () -> {
                    ItemStack stack = new ItemStack(Material.FIREWORK_ROCKET);
                    stack.editMeta(
                            FireworkMeta.class,
                            m -> {
                                m.setPower(2);
                                m.addEffect(effect(FireworkEffect.Type.BALL_LARGE));
                            });
                    return stack;
                });
        items.put(
                "crossbow",
                () -> {
                    ItemStack stack = new ItemStack(Material.CROSSBOW);
                    stack.editMeta(
                            CrossbowMeta.class,
                            m -> m.setChargedProjectiles(List.of(loadedArrow())));
                    return stack;
                });
        items.put(
                "star",
                () -> {
                    ItemStack stack = new ItemStack(Material.FIREWORK_STAR);
                    stack.editMeta(
                            FireworkEffectMeta.class,
                            m -> m.setEffect(effect(FireworkEffect.Type.CREEPER)));
                    return stack;
                });
        items.put(
                "stored",
                () -> {
                    ItemStack stack = new ItemStack(Material.ENCHANTED_BOOK);
                    stack.editMeta(
                            EnchantmentStorageMeta.class,
                            m -> m.addStoredEnchant(Enchantment.SHARPNESS, 3, false));
                    return stack;
                });
        items.put(
                "leather",
                () -> {
                    ItemStack stack = new ItemStack(Material.LEATHER_BOOTS);
                    stack.editMeta(
                            LeatherArmorMeta.class, m -> m.setColor(Color.fromRGB(0x00ff00)));
                    return stack;
                });
        items.put(
                "banner",
                () -> {
                    ItemStack stack = new ItemStack(Material.WHITE_BANNER);
                    stack.editMeta(
                            BannerMeta.class,
                            m -> m.addPattern(new Pattern(DyeColor.RED, PatternType.CREEPER)));
                    return stack;
                });
        items.put(
                "skull",
                () -> {
                    ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
                    stack.editMeta(SkullMeta.class, m -> m.setPlayerProfile(fixedProfile()));
                    return stack;
                });
        return items;
    }

    private void show(Player player, String name, Supplier<ItemStack> item) {
        try {
            player.getInventory().setHeldItemSlot(0);
            player.getInventory().setItemInMainHand(item.get());
            Bukkit.dispatchCommand(
                    Bukkit.getConsoleSender(), "data get entity " + BOT + " SelectedItem");
        } catch (Throwable t) {
            say("show " + name + " threw " + family(t));
        }
    }

    // --- values that went through an item in the inventory -------------------------------------

    private static ItemMeta slot(Player player, ItemStack stack) {
        player.getInventory().setHeldItemSlot(0);
        player.getInventory().setItemInMainHand(stack);
        return player.getInventory().getItemInMainHand().getItemMeta();
    }

    private static ItemStack game(String input) {
        return Bukkit.getItemFactory().createItemStack(input);
    }

    private void lists(Player player) {
        ItemStack stack = new ItemStack(Material.PAPER);
        stack.editMeta(m -> {
            PersistentDataContainer pdc = m.getPersistentDataContainer();
            pdc.set(key("li"), PersistentDataType.LIST.integers(), List.of(1, 2));
            pdc.set(key("lz"), PersistentDataType.LIST.booleans(), List.of(true, false));
            pdc.set(key("lb"), PersistentDataType.LIST.bytes(), List.of((byte) 3));
            pdc.set(key("ls"), PersistentDataType.LIST.shorts(), List.of((short) 4));
            pdc.set(key("ll"), PersistentDataType.LIST.longs(), List.of(5L));
            pdc.set(key("lf"), PersistentDataType.LIST.floats(), List.of(1.5f));
            pdc.set(key("ld"), PersistentDataType.LIST.doubles(), List.of(2.5));
            pdc.set(key("ia"), PersistentDataType.INTEGER_ARRAY, new int[] {7});
        });
        PersistentDataContainer read = slot(player, stack).getPersistentDataContainer();
        line("list integers", () -> read.get(key("li"), PersistentDataType.LIST.integers()));
        line("list booleans", () -> read.get(key("lz"), PersistentDataType.LIST.booleans()));
        line("list bytes", () -> read.get(key("lb"), PersistentDataType.LIST.bytes()));
        line("list shorts", () -> read.get(key("ls"), PersistentDataType.LIST.shorts()));
        line("list longs", () -> read.get(key("ll"), PersistentDataType.LIST.longs()));
        line("list floats", () -> read.get(key("lf"), PersistentDataType.LIST.floats()));
        line("list doubles", () -> read.get(key("ld"), PersistentDataType.LIST.doubles()));
        line("list is array", () -> read.has(key("li"), PersistentDataType.INTEGER_ARRAY));
    }

    private String numbers(PersistentDataContainer pdc) {
        return pdc.get(key("dn"), PersistentDataType.DOUBLE)
                + " "
                + pdc.get(key("du"), PersistentDataType.DOUBLE)
                + " "
                + pdc.get(key("dd"), PersistentDataType.DOUBLE)
                + " "
                + pdc.get(key("fn"), PersistentDataType.FLOAT)
                + " "
                + pdc.get(key("fu"), PersistentDataType.FLOAT)
                + " "
                + pdc.get(key("s"), PersistentDataType.STRING);
    }

    private void nonFinite(Player player) {
        ItemStack stack = new ItemStack(Material.PAPER);
        stack.editMeta(m -> {
            PersistentDataContainer pdc = m.getPersistentDataContainer();
            pdc.set(key("dn"), PersistentDataType.DOUBLE, Double.NaN);
            pdc.set(key("du"), PersistentDataType.DOUBLE, Double.POSITIVE_INFINITY);
            pdc.set(key("dd"), PersistentDataType.DOUBLE, Double.NEGATIVE_INFINITY);
            pdc.set(key("fn"), PersistentDataType.FLOAT, Float.NaN);
            pdc.set(key("fu"), PersistentDataType.FLOAT, Float.POSITIVE_INFINITY);
            pdc.set(key("s"), PersistentDataType.STRING, "NaNd");
        });
        line(
                "non finite detached",
                () -> numbers(stack.getItemMeta().getPersistentDataContainer()));
        ItemMeta read = slot(player, stack);
        line("non finite slot", () -> numbers(read.getPersistentDataContainer()));
        read.getPersistentDataContainer().set(key("other"), PersistentDataType.INTEGER, 1);
        ItemStack held = player.getInventory().getItemInMainHand();
        held.setItemMeta(read);
        line(
                "non finite rewritten",
                () -> numbers(slot(player, held).getPersistentDataContainer()));

        ItemStack made = game("minecraft:brick[custom_data={mine:1e999d,word:\"Infinityd\"}]");
        ItemMeta edited = made.getItemMeta();
        edited.getPersistentDataContainer().set(key("n"), PersistentDataType.INTEGER, 1);
        made.setItemMeta(edited);
        slot(player, made);
        Bukkit.dispatchCommand(
                Bukkit.getConsoleSender(), "data get entity " + BOT + " SelectedItem");
    }

    private void amplifiers(Player player) {
        for (int amplifier : new int[] {127, 128, 200, 255}) {
            ItemStack stack = new ItemStack(Material.POTION);
            stack.editMeta(
                    PotionMeta.class,
                    m ->
                            m.addCustomEffect(
                                    new PotionEffect(PotionEffectType.SPEED, 100, amplifier),
                                    true));
            line("amplifier " + amplifier, () -> effects((PotionMeta) slot(player, stack)));
        }
    }

    private void conflicts() {
        for (List<Enchantment> pair :
                List.of(
                        List.of(Enchantment.SHARPNESS, Enchantment.SMITE),
                        List.of(Enchantment.SHARPNESS, Enchantment.SHARPNESS),
                        List.of(Enchantment.LOYALTY, Enchantment.CHANNELING),
                        List.of(Enchantment.LOYALTY, Enchantment.RIPTIDE),
                        List.of(Enchantment.MENDING, Enchantment.INFINITY),
                        List.of(Enchantment.UNBREAKING, Enchantment.MENDING))) {
            EnchantmentStorageMeta book =
                    meta(Material.ENCHANTED_BOOK, EnchantmentStorageMeta.class);
            book.addStoredEnchant(pair.get(0), 1, true);
            ItemMeta plain = new ItemStack(Material.DIAMOND_SWORD).getItemMeta();
            plain.addEnchant(pair.get(0), 1, true);
            line(
                    "conflict "
                            + pair.get(0).getKey().getKey()
                            + " "
                            + pair.get(1).getKey().getKey(),
                    () ->
                            book.hasConflictingStoredEnchant(pair.get(1))
                                    + " "
                                    + plain.hasConflictingEnchant(pair.get(1))
                                    + " "
                                    + pair.get(0).conflictsWith(pair.get(1)));
        }
    }

    private void horse() {
        List<Material> materials =
                List.of(
                        Material.LEATHER_HELMET,
                        Material.LEATHER_HORSE_ARMOR,
                        Material.WOLF_ARMOR,
                        Material.STONE,
                        Material.AIR);
        for (Material from : materials.subList(0, 3)) {
            ItemMeta meta = new ItemStack(from).getItemMeta();
            for (Material to : materials) {
                // Paper throws for a horse armour meta asked about air (ADR-048).
                if (from == Material.LEATHER_HORSE_ARMOR && to == Material.AIR) {
                    continue;
                }
                line(
                        "horse applicable " + from + " " + to,
                        () -> Bukkit.getItemFactory().isApplicable(meta, to));
                if (to != Material.AIR) {
                    line(
                            "horse apply " + from + " " + to,
                            () -> {
                                ItemMeta named = new ItemStack(from).getItemMeta();
                                named.setDisplayName("h");
                                return apply(new ItemStack(to), named);
                            });
                }
            }
        }
    }

    private void noColour(Player player) {
        line(
                "nocolour star",
                () -> {
                    FireworkEffectMeta m =
                            (FireworkEffectMeta)
                                    game("minecraft:firework_star[firework_explosion={shape:\"star\"}]")
                                            .getItemMeta();
                    return m.hasEffect() + " " + describe(m.getEffect());
                });
        line(
                "nocolour rocket",
                () -> {
                    FireworkMeta m =
                            (FireworkMeta)
                                    game("minecraft:firework_rocket[fireworks={explosions:[{shape:\"star\"}]}]")
                                            .getItemMeta();
                    return m.hasEffects() + " " + m.getEffectsSize() + " " + m.hasPower();
                });
        line(
                "nocolour built",
                () -> {
                    ItemStack stack = new ItemStack(Material.FIREWORK_STAR);
                    stack.editMeta(
                            FireworkEffectMeta.class,
                            m ->
                                    m.setEffect(
                                            FireworkEffect.builder()
                                                    .with(FireworkEffect.Type.STAR)
                                                    .build()));
                    return describe(((FireworkEffectMeta) slot(player, stack)).getEffect());
                });
    }

    private void shields() {
        for (String input :
                List.of(
                        "minecraft:shield",
                        "minecraft:shield[base_color=\"red\"]",
                        "minecraft:shield[banner_patterns=[{pattern:\"minecraft:creeper\",color:\"blue\"}]]",
                        "minecraft:shield[base_color=\"red\",banner_patterns=[{pattern:\"minecraft:creeper\",color:\"blue\"}]]")) {
            line(
                    "shield " + input.substring(16),
                    () -> {
                        ItemMeta meta = game(input).getItemMeta();
                        BlockStateMeta state = (BlockStateMeta) meta;
                        BannerMeta banner = (BannerMeta) meta;
                        String before = state.hasBlockState() + " " + banner.numberOfPatterns();
                        state.clearBlockState();
                        return before
                                + " "
                                + state.hasBlockState()
                                + " "
                                + banner.numberOfPatterns();
                    });
        }
        line(
                "asmeta banner shield",
                () -> {
                    BannerMeta banner = meta(Material.WHITE_BANNER, BannerMeta.class);
                    banner.addPattern(new Pattern(DyeColor.RED, PatternType.CREEPER));
                    ItemMeta shield = Bukkit.getItemFactory().asMetaFor(banner, Material.SHIELD);
                    return ((BannerMeta) shield).numberOfPatterns();
                });
        line(
                "asmeta shield banner",
                () -> {
                    ItemMeta shield =
                            game("minecraft:shield[banner_patterns=[{pattern:\"minecraft:creeper\",color:\"blue\"}]]")
                                    .getItemMeta();
                    ItemMeta banner =
                            Bukkit.getItemFactory().asMetaFor(shield, Material.WHITE_BANNER);
                    return ((BannerMeta) banner).numberOfPatterns();
                });
        line(
                "asmeta air",
                () -> Bukkit.getItemFactory().asMetaFor(named(Material.STONE), Material.AIR));
    }

    private static String fields(ItemMeta meta) {
        BookMeta book = (BookMeta) meta;
        return book.hasTitle()
                + " '"
                + book.getTitle()
                + "' "
                + book.hasAuthor()
                + " '"
                + book.getAuthor()
                + "' "
                + book.hasGeneration()
                + " "
                + book.getGeneration();
    }

    private void bookFields(Player player) {
        Map<String, java.util.function.Consumer<BookMeta>> edits = new java.util.LinkedHashMap<>();
        edits.put("author", m -> m.setAuthor("a"));
        edits.put("title", m -> m.setTitle("t"));
        edits.put("pages", m -> m.addPage("p"));
        edits.put("empty title", m -> m.setTitle(""));
        edits.put("empty author", m -> m.setAuthor(""));
        edits.put(
                "title gone",
                m -> {
                    m.setTitle("");
                    m.setTitle(null);
                });
        edits.forEach((name, edit) -> {
            BookMeta book = meta(Material.WRITTEN_BOOK, BookMeta.class);
            edit.accept(book);
            line("book " + name + " meta", () -> fields(book));
            ItemStack stack = new ItemStack(Material.WRITTEN_BOOK);
            stack.setItemMeta(book);
            line(
                    "book " + name + " slot",
                    () -> fields(slot(player, stack)) + " " + stack.hasItemMeta());
        });
        line(
                "book set empty title",
                () -> meta(Material.WRITTEN_BOOK, BookMeta.class).setTitle(""));
        line(
                "book signed factory",
                () -> {
                    BookMeta draft = meta(Material.WRITABLE_BOOK, BookMeta.class);
                    draft.addPage("d");
                    return fields(Bukkit.getItemFactory().asMetaFor(draft, Material.WRITTEN_BOOK));
                });
    }

    private void namesAndOwners(Player player) {
        for (String name : List.of("", "x")) {
            line(
                    "display name '" + name + "'",
                    () -> {
                        ItemMeta meta = named(Material.STONE);
                        meta.setDisplayName(name);
                        return meta.hasDisplayName() + " '" + meta.getDisplayName() + "'";
                    });
        }
        line(
                "display name component empty",
                () -> {
                    ItemMeta meta = named(Material.STONE);
                    meta.displayName(Component.empty());
                    return meta.hasDisplayName() + " '" + meta.getDisplayName() + "'";
                });
        line(
                "owner no name",
                () -> {
                    ItemStack stack = new ItemStack(Material.PLAYER_HEAD);
                    PlayerProfile profile = Bukkit.createProfile(new UUID(1, 2));
                    profile.setProperty(new ProfileProperty("textures", "e30="));
                    stack.editMeta(SkullMeta.class, m -> m.setPlayerProfile(profile));
                    SkullMeta m = (SkullMeta) slot(player, stack);
                    return m.hasOwner()
                            + " "
                            + m.getOwner()
                            + " "
                            + m.getOwningPlayer().getUniqueId();
                });
        line(
                "owner empty",
                () -> {
                    SkullMeta m = meta(Material.PLAYER_HEAD, SkullMeta.class);
                    return m.setOwner("") + " " + m.hasOwner() + " '" + m.getOwner() + "'";
                });
    }

    private void retyped() {
        line(
                "settype dyed",
                () -> {
                    ItemStack stack = new ItemStack(Material.LEATHER_HELMET);
                    stack.editMeta(
                            LeatherArmorMeta.class,
                            m -> {
                                m.setColor(Color.RED);
                                m.setDisplayName("n");
                            });
                    stack.setType(Material.STONE);
                    String name = stack.getItemMeta().getDisplayName();
                    stack.setType(Material.LEATHER_HELMET);
                    return name + " " + ((LeatherArmorMeta) stack.getItemMeta()).isDyed();
                });
        line(
                "settype potion",
                () -> {
                    ItemStack stack = new ItemStack(Material.POTION);
                    stack.editMeta(PotionMeta.class, m -> m.setColor(Color.RED));
                    stack.setType(Material.SPLASH_POTION);
                    return ((PotionMeta) stack.getItemMeta()).hasColor();
                });
        line(
                "settype book",
                () -> {
                    ItemStack stack = new ItemStack(Material.WRITABLE_BOOK);
                    stack.editMeta(BookMeta.class, m -> m.addPage("d"));
                    stack.setType(Material.WRITTEN_BOOK);
                    return ((BookMeta) stack.getItemMeta()).getPages()
                            + " "
                            + fields(stack.getItemMeta());
                });
    }

    // --- the byte form --------------------------------------------------------------------------

    private void bytes(Player player) {
        ItemStack stack = new ItemStack(Material.PAPER);
        stack.editMeta(m -> {
            PersistentDataContainer pdc = m.getPersistentDataContainer();
            pdc.set(key("dn"), PersistentDataType.DOUBLE, Double.NaN);
            pdc.set(key("du"), PersistentDataType.DOUBLE, Double.POSITIVE_INFINITY);
            pdc.set(key("dd"), PersistentDataType.DOUBLE, Double.NEGATIVE_INFINITY);
            pdc.set(key("fn"), PersistentDataType.FLOAT, Float.NaN);
            pdc.set(key("fu"), PersistentDataType.FLOAT, Float.POSITIVE_INFINITY);
            pdc.set(key("s"), PersistentDataType.STRING, "NaNd");
            pdc.set(key("li"), PersistentDataType.LIST.integers(), List.of(1, 2));
        });
        slot(player, stack);
        ItemStack back =
                ItemStack.deserializeBytes(
                        player.getInventory().getItemInMainHand().serializeAsBytes());
        line("bytes numbers", () -> numbers(back.getItemMeta().getPersistentDataContainer()));
        line("bytes slot", () -> numbers(slot(player, back).getPersistentDataContainer()));
    }

    // --- block state data across item types --------------------------------------------------

    private static ItemStack filled(Material type, int number) {
        return game(
                type.getKey()
                        + "[container=[{slot:0,item:{id:\"minecraft:stone\",count:3}}],lock=\"k\","
                        + "container_loot={loot_table:\"minecraft:chests/simple_dungeon\"},"
                        + "block_entity_data={id:\"minecraft:shulker_box\",CustomName:'\"x\"'},"
                        + "custom_name='\"case-"
                        + number
                        + "\"']");
    }

    private void holding(Player player, int number, Supplier<ItemStack> result) {
        try {
            player.getInventory().setHeldItemSlot(0);
            player.getInventory().setItemInMainHand(result.get());
            Bukkit.dispatchCommand(
                    Bukkit.getConsoleSender(), "data get entity " + BOT + " SelectedItem");
        } catch (Throwable t) {
            say("case " + number + " threw " + family(t));
        }
    }

    private ItemStack apply(int number, ItemMeta meta, Material target) {
        ItemStack stack = new ItemStack(target);
        boolean applied = stack.setItemMeta(meta);
        say("case " + number + " applied = " + applied);
        if (!applied) {
            ItemMeta named = stack.getItemMeta();
            named.displayName(Component.text("case-" + number));
            stack.setItemMeta(named);
        }
        return stack;
    }

    private static ItemStack contents(Material type, int number) {
        return game(
                type.getKey()
                        + "[container=[{slot:0,item:{id:\"minecraft:stone\",count:3}}],"
                        + "custom_name='\"case-"
                        + number
                        + "\"']");
    }

    /** The meta goes back onto the stack it was read from, as most plugins do. */
    private static ItemStack renamed(ItemStack stack) {
        ItemMeta meta = stack.getItemMeta();
        meta.lore(List.of(Component.text("edited")));
        stack.setItemMeta(meta);
        return stack;
    }

    private void sameType(Player player) {
        holding(player, 14, () -> renamed(filled(Material.SHULKER_BOX, 14)));
        holding(
                player,
                15,
                () ->
                        apply(
                                15,
                                filled(Material.SHULKER_BOX, 15).getItemMeta(),
                                Material.SHULKER_BOX));
        holding(
                player,
                16,
                () -> {
                    ItemMeta meta = filled(Material.SHULKER_BOX, 16).getItemMeta();
                    return apply(
                            16,
                            Bukkit.getItemFactory().asMetaFor(meta, Material.SHULKER_BOX),
                            Material.SHULKER_BOX);
                });
        holding(player, 17, () -> renamed(contents(Material.SHULKER_BOX, 17)));
        holding(
                player,
                18,
                () ->
                        apply(
                                18,
                                contents(Material.SHULKER_BOX, 18).getItemMeta(),
                                Material.SHULKER_BOX));
        holding(
                player,
                19,
                () ->
                        apply(
                                19,
                                contents(Material.SHULKER_BOX, 19).getItemMeta(),
                                Material.RED_SHULKER_BOX));
        holding(
                player,
                20,
                () -> {
                    ItemMeta meta = contents(Material.SHULKER_BOX, 20).getItemMeta();
                    return apply(
                            20,
                            Bukkit.getItemFactory().asMetaFor(meta, Material.RED_SHULKER_BOX),
                            Material.RED_SHULKER_BOX);
                });
        holding(
                player,
                21,
                () -> {
                    ItemStack stack = contents(Material.SHULKER_BOX, 21);
                    stack.setType(Material.RED_SHULKER_BOX);
                    return stack;
                });
        holding(
                player,
                22,
                () -> {
                    ItemStack stack = contents(Material.SHULKER_BOX, 22);
                    stack.setType(Material.STONE);
                    return stack;
                });
        holding(
                player,
                23,
                () -> apply(23, contents(Material.SHULKER_BOX, 23).getItemMeta(), Material.CHEST));
        holding(player, 24, () -> renamed(filled(Material.CHEST, 24)));
    }

    private void blockStates(Player player) {
        List<Material> targets =
                List.of(Material.RED_SHULKER_BOX, Material.CHEST, Material.FURNACE, Material.STONE);
        int number = 0;
        for (Material target : targets) {
            int id = ++number;
            holding(
                    player,
                    id,
                    () -> {
                        ItemStack stack = filled(Material.SHULKER_BOX, id);
                        stack.setType(target);
                        return stack;
                    });
        }
        for (Material target : targets) {
            int id = ++number;
            holding(
                    player,
                    id,
                    () -> {
                        ItemMeta meta = filled(Material.SHULKER_BOX, id).getItemMeta();
                        ItemStack stack = new ItemStack(target);
                        stack.setItemMeta(Bukkit.getItemFactory().asMetaFor(meta, target));
                        return stack;
                    });
        }
        for (Material target : targets) {
            int id = ++number;
            holding(
                    player,
                    id,
                    () -> {
                        return apply(id, filled(Material.SHULKER_BOX, id).getItemMeta(), target);
                    });
        }
        int back = ++number;
        holding(
                player,
                back,
                () -> {
                    ItemStack stack = filled(Material.SHULKER_BOX, back);
                    stack.setType(Material.STONE);
                    stack.setType(Material.SHULKER_BOX);
                    return stack;
                });
    }

    // --- an item made by the game, edited by a plugin ----------------------------------------

    private void preexisting(Player player) {
        player.getInventory().setHeldItemSlot(0);
        player.getInventory().setItemInMainHand(null);
        Bukkit.dispatchCommand(
                Bukkit.getConsoleSender(),
                "item replace entity "
                        + BOT
                        + " weapon.mainhand with minecraft:stone[custom_data="
                        + "{PublicBukkitValues:{\"fixture:old\":5},other:[I;1,2],flag:1b}]");
        Bukkit.getScheduler()
                .runTaskLater(
                        this,
                        () -> {
                            ItemStack held = player.getInventory().getItemInMainHand();
                            ItemMeta meta = held.getItemMeta();
                            PersistentDataContainer pdc = meta.getPersistentDataContainer();
                            line(
                                    "existing old",
                                    () -> pdc.get(key("old"), PersistentDataType.INTEGER));
                            pdc.set(key("new"), PersistentDataType.STRING, "n");
                            held.setItemMeta(meta);
                            player.getInventory().setItemInMainHand(held);
                            Bukkit.dispatchCommand(
                                    Bukkit.getConsoleSender(),
                                    "data get entity " + BOT + " SelectedItem");
                        },
                        2L);
    }
}
