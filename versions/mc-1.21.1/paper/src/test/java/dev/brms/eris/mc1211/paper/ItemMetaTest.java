// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.brms.eris.bridge.ItemSnapshot;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.UUID;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.ClickEvent;
import net.md_5.bungee.api.chat.HoverEvent;
import net.md_5.bungee.api.chat.TextComponent;
import net.md_5.bungee.api.chat.hover.content.Text;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.DyeColor;
import org.bukkit.FireworkEffect;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.block.banner.Pattern;
import org.bukkit.block.banner.PatternType;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.enchantments.Enchantment;
import org.bukkit.inventory.ItemFlag;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.BannerMeta;
import org.bukkit.inventory.meta.BlockStateMeta;
import org.bukkit.inventory.meta.BookMeta;
import org.bukkit.inventory.meta.CrossbowMeta;
import org.bukkit.inventory.meta.FireworkEffectMeta;
import org.bukkit.inventory.meta.FireworkMeta;
import org.bukkit.inventory.meta.ItemMeta;
import org.bukkit.inventory.meta.LeatherArmorMeta;
import org.bukkit.inventory.meta.PotionMeta;
import org.bukkit.inventory.meta.SkullMeta;
import org.bukkit.inventory.meta.WritableBookMeta;
import org.bukkit.persistence.PersistentDataContainer;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.potion.PotionEffect;
import org.bukkit.potion.PotionEffectType;
import org.bukkit.potion.PotionType;
import org.bukkit.profile.PlayerTextures;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-048 over the fake bridge: meta subtypes, the item container and profile textures. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class ItemMetaTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private ItemStack stack(String key) {
        return stack(ItemSnapshot.of("minecraft:" + key, 1));
    }

    private ItemStack stack(ItemSnapshot snapshot) {
        return ((ErisServer) Bukkit.getServer()).items().stack(snapshot);
    }

    private static ItemSnapshot snapshot(ItemStack stack) {
        return ((ErisItemStack) stack).snapshot();
    }

    private static NamespacedKey key(String name) {
        return new NamespacedKey("test", name);
    }

    @Test
    void theSubtypeFollowsTheItem() {
        assertThat(stack("written_book").getItemMeta()).isInstanceOf(BookMeta.class);
        assertThat(stack("writable_book").getItemMeta())
                .isInstanceOf(BookMeta.class)
                .isInstanceOf(WritableBookMeta.class);
        assertThat(stack("tipped_arrow").getItemMeta()).isInstanceOf(PotionMeta.class);
        assertThat(stack("firework_rocket").getItemMeta()).isInstanceOf(FireworkMeta.class);
        assertThat(stack("firework_star").getItemMeta()).isInstanceOf(FireworkEffectMeta.class);
        assertThat(stack("zombie_head").getItemMeta()).isInstanceOf(SkullMeta.class);
        assertThat(stack("leather_boots").getItemMeta()).isInstanceOf(LeatherArmorMeta.class);
        assertThat(stack("red_banner").getItemMeta()).isInstanceOf(BannerMeta.class);
        assertThat(stack("shulker_box").getItemMeta()).isInstanceOf(BlockStateMeta.class);
        assertThat(stack("crossbow").getItemMeta()).isInstanceOf(CrossbowMeta.class);
        assertThat(stack("stone").getItemMeta()).isNotInstanceOf(BlockStateMeta.class);
        assertThat(stack(ItemSnapshot.of("mod:player_head", 1)).getItemMeta())
                .isNotInstanceOf(SkullMeta.class);
    }

    @Test
    void aCrossbowHoldsItsProjectilesWholeAndInOrder() {
        CrossbowMeta meta = (CrossbowMeta) stack("crossbow").getItemMeta();
        assertThat(meta.hasChargedProjectiles()).isFalse();
        assertThat(meta.getChargedProjectiles()).isEmpty();

        ItemSnapshot modded =
                new ItemSnapshot(
                        "mod:bolt",
                        1,
                        Map.of("mod:charge", "{power:3b}"),
                        java.util.Set.of("minecraft:lore"),
                        null);
        meta.addChargedProjectile(stack(modded));
        meta.addChargedProjectile(stack("arrow"));
        meta.addChargedProjectile(stack("stick"));

        ItemStack crossbow = stack("crossbow");
        assertThat(crossbow.setItemMeta(meta)).isTrue();
        CrossbowMeta read = (CrossbowMeta) crossbow.getItemMeta();
        assertThat(read).isEqualTo(meta);
        assertThat(read.getChargedProjectiles())
                .extracting(item -> snapshot(item).typeKey())
                .containsExactly("mod:bolt", "minecraft:arrow", "minecraft:stick");
        ItemSnapshot back = snapshot(read.getChargedProjectiles().get(0));
        assertThat(back.set()).isEqualTo(modded.set());
        assertThat(back.removed()).isEqualTo(modded.removed());

        read.setChargedProjectiles(java.util.List.of());
        assertThat(read.hasChargedProjectiles()).isFalse();
        assertThat(snapshot(crossbow).set()).containsKey("minecraft:charged_projectiles");
        crossbow.setItemMeta(read);
        assertThat(snapshot(crossbow).set()).doesNotContainKey("minecraft:charged_projectiles");
    }

    /** The game's stack codec holds 1 to 99 and reads anything else as one. */
    @Test
    void aProjectileCountAboveTheCodecsIsCutToItsLargest() {
        CrossbowMeta meta = (CrossbowMeta) stack("crossbow").getItemMeta();
        ItemStack arrows = stack("arrow");
        arrows.setAmount(127);

        meta.addChargedProjectile(arrows);

        assertThat(meta.getChargedProjectiles().get(0).getAmount()).isEqualTo(99);
    }

    @Test
    void aCrossbowRefusesNoItemAndAnEmptyOne() {
        CrossbowMeta meta = (CrossbowMeta) stack("crossbow").getItemMeta();
        meta.addChargedProjectile(stack("arrow"));

        assertThatThrownBy(() -> meta.addChargedProjectile(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> meta.addChargedProjectile(stack("air")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(meta.getChargedProjectiles()).hasSize(1);
        meta.setChargedProjectiles(null);
        assertThat(meta.hasChargedProjectiles()).isFalse();
    }

    /** The map Paper's {@code CraftMetaCrossbow} writes, and Eris's own. */
    @Test
    void aCrossbowIsReadFromPapersMapAndFromItsOwn() {
        CrossbowMeta meta = (CrossbowMeta) stack("crossbow").getItemMeta();
        meta.addChargedProjectile(stack("spectral_arrow"));

        var paper =
                ErisItemMeta.deserialize(
                        Map.of(
                                "meta-type",
                                "CROSSBOW",
                                "charged-projectiles",
                                java.util.List.of(stack("spectral_arrow"))));
        assertThat(paper).isInstanceOf(CrossbowMeta.class).isEqualTo(meta);
        assertThat(ErisItemMeta.deserialize(meta.serialize())).isEqualTo(meta);
    }

    @Test
    void theContainerUsesPapersLayoutAndWritesTheRestOfTheCustomDataBack() {
        // Only the text the binding writes: whether the game reads the types back is for
        // WireSnbtTest and the differential.
        ItemStack item =
                stack(
                        new ItemSnapshot(
                                "minecraft:stone",
                                1,
                                Map.of(
                                        "minecraft:custom_data",
                                        "{PublicBukkitValues:{\"test:old\":5},big:[L;1L,-2L],"
                                                + "bytes:[B;1B],empty:[I;],flag:1b,id:[I;1,2,3,4],"
                                                + "nan:NaNd}",
                                        "mod:blob",
                                        "{x:1}"),
                                Set.of(),
                                null));
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        assertThat(pdc.get(key("old"), PersistentDataType.INTEGER)).isEqualTo(5);
        pdc.set(key("text"), PersistentDataType.STRING, "a'b");
        item.setItemMeta(meta);
        assertThat(snapshot(item).set().get("minecraft:custom_data"))
                .isEqualTo(
                        "{PublicBukkitValues:{\"test:old\":5,\"test:text\":\"a'b\"},"
                                + "big:[L;1L,-2L],bytes:[B;1B],empty:[I;],flag:1b,"
                                + "id:[I;1,2,3,4],nan:NaNd}");
        assertThat(snapshot(item).set().get("mod:blob")).isEqualTo("{x:1}");
        assertThat(item.getPersistentDataContainer().getKeys())
                .containsExactlyInAnyOrder(key("old"), key("text"));
    }

    @Test
    void theContainerHandlesEveryTypeAndIsCopiedByValue() throws IOException {
        ItemStack item = stack("stone");
        ItemMeta meta = item.getItemMeta();
        PersistentDataContainer pdc = meta.getPersistentDataContainer();
        pdc.set(key("bool"), PersistentDataType.BOOLEAN, true);
        pdc.set(key("long"), PersistentDataType.LONG, 7L);
        pdc.set(key("bytes"), PersistentDataType.BYTE_ARRAY, new byte[] {1});
        PersistentDataContainer inner = pdc.getAdapterContext().newPersistentDataContainer();
        inner.set(key("x"), PersistentDataType.DOUBLE, 1.5);
        pdc.set(key("nested"), PersistentDataType.TAG_CONTAINER, inner);
        pdc.set(key("list"), PersistentDataType.LIST.integers(), List.of(1, 2));
        inner.set(key("x"), PersistentDataType.DOUBLE, 9.0);
        assertThat(
                        pdc.get(key("nested"), PersistentDataType.TAG_CONTAINER)
                                .get(key("x"), PersistentDataType.DOUBLE))
                .isEqualTo(1.5);
        assertThat(pdc.get(key("bool"), PersistentDataType.BOOLEAN)).isTrue();
        assertThat(pdc.get(key("list"), PersistentDataType.LIST.integers())).containsExactly(1, 2);
        assertThat(pdc.has(key("list"), PersistentDataType.LIST.strings())).isFalse();
        assertThat(pdc.has(key("long"), PersistentDataType.STRING)).isFalse();
        assertThatThrownBy(() -> pdc.get(key("long"), PersistentDataType.STRING))
                .isInstanceOf(IllegalArgumentException.class);

        PersistentDataContainer copy = pdc.getAdapterContext().newPersistentDataContainer();
        copy.readFromBytes(pdc.serializeToBytes(), true);
        assertThat(copy).isEqualTo(pdc);
        assertThatThrownBy(() -> copy.readFromBytes(new byte[] {10, 0, 0, 7, 0, 1, 'a', 127}))
                .isInstanceOf(IOException.class);

        pdc.getKeys().forEach(pdc::remove);
        item.setItemMeta(meta);
        assertThat(snapshot(item).set()).doesNotContainKey("minecraft:custom_data");
    }

    @Test
    void booksKeepTheirContentAcrossTheTwoForms() {
        ItemStack draft = stack("writable_book");
        BookMeta meta = (BookMeta) draft.getItemMeta();
        meta.addPage("one", "x".repeat(2000));
        assertThat(meta.setTitle("ignored")).isFalse();
        assertThat(meta.hasTitle()).isFalse();
        assertThat(meta.getPage(2)).hasSize(1024);
        draft.setItemMeta(meta);

        ItemStack signed = stack("written_book");
        assertThat(signed.setItemMeta(draft.getItemMeta())).isFalse();
        signed.setItemMeta(
                Bukkit.getItemFactory().asMetaFor(draft.getItemMeta(), signed.getType()));
        BookMeta book = (BookMeta) signed.getItemMeta();
        assertThat(book.getPage(1)).isEqualTo("one");
        assertThat(book.setTitle("x".repeat(33))).isFalse();
        book.setTitle("T");
        book.setAuthor("A");
        book.setGeneration(BookMeta.Generation.TATTERED);
        signed.setItemMeta(book);
        assertThat(snapshot(signed).set()).containsOnlyKeys("minecraft:written_book_content");
        assertThat(((BookMeta) signed.getItemMeta()).getGeneration())
                .isEqualTo(BookMeta.Generation.TATTERED);
        assertThatThrownBy(() -> book.getPage(3)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void spigotPagesOfAWrittenBookKeepTheirEvents() {
        ItemStack signed = stack("written_book");
        BookMeta meta = (BookMeta) signed.getItemMeta();
        BookMeta.Spigot spigot = meta.spigot();
        TextComponent link = new TextComponent("link");
        link.setClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/spawn"));
        link.setHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, new Text("tip")));

        spigot.addPage(new BaseComponent[] {link}, null);
        assertThat(meta.getPageCount()).isEqualTo(2);
        assertEvents(spigot.getPage(1));
        assertThat(BaseComponent.toPlainText(spigot.getPage(2))).isEmpty();

        signed.setItemMeta(meta);
        BookMeta.Spigot read = ((BookMeta) signed.getItemMeta()).spigot();
        assertEvents(read.getPage(1));
        assertThat(meta.page(1).clickEvent())
                .isEqualTo(net.kyori.adventure.text.event.ClickEvent.runCommand("/spawn"));
        assertThat(meta.page(1).hoverEvent()).isNotNull();

        spigot.setPage(2, link);
        assertEvents(spigot.getPage(2));
        spigot.setPage(2, (BaseComponent[]) null);
        assertThat(BaseComponent.toPlainText(spigot.getPage(2))).isEmpty();

        spigot.setPages(page("a"), page("b"), page("x".repeat(2000)));
        assertThat(meta.getPageCount()).isEqualTo(3);
        assertThat(BaseComponent.toPlainText(spigot.getPage(3))).hasSize(2000);
        spigot.setPages(java.util.Collections.singletonList(new BaseComponent[] {link}));
        assertThat(meta.getPageCount()).isOne();

        java.util.List<BaseComponent[]> pages = spigot.getPages();
        spigot.addPage(page("later"));
        assertThat(pages).hasSize(1);
        assertEvents(pages.get(0));
        pages.get(0)[0].setClickEvent(null);
        assertEvents(pages.get(0));
        assertThatThrownBy(() -> pages.add(page("no")))
                .isInstanceOf(UnsupportedOperationException.class);

        assertThatThrownBy(() -> spigot.getPage(0)).hasMessage("Invalid page number");
        assertThatThrownBy(() -> spigot.getPage(3)).hasMessage("Invalid page number");
        assertThatThrownBy(() -> spigot.setPage(3, link))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid page number 3/2");

        spigot.setPages(new java.util.ArrayList<BaseComponent[]>());
        assertThat(meta.hasPages()).isFalse();
    }

    @Test
    void spigotPagesOfAWritableBookAreLegacyText() {
        ItemStack draft = stack("writable_book");
        BookMeta meta = (BookMeta) draft.getItemMeta();
        BookMeta.Spigot spigot = meta.spigot();
        TextComponent red = new TextComponent("red");
        red.setColor(net.md_5.bungee.api.ChatColor.RED);

        spigot.addPage(new BaseComponent[] {red}, null);
        assertThat(meta.getPage(1)).isEqualTo("\u00a7cred");
        assertThat(meta.getPage(2)).isEmpty();
        assertThat(spigot.getPage(1)[0].toLegacyText()).contains("\u00a7cred");

        // Unlike the String setters, not cut at 1024, as on Paper.
        spigot.setPage(2, page("x".repeat(2000)));
        assertThat(meta.getPage(2)).hasSize(2000);
        spigot.setPage(2, (BaseComponent[]) null);
        assertThat(meta.getPage(2)).isEmpty();

        spigot.setPages(page("a"), page("b"));
        assertThat(meta.getPages()).containsExactly("a", "b");
        spigot.setPages(java.util.Collections.singletonList(page("c")));
        assertThat(meta.getPages()).containsExactly("c");

        java.util.List<BaseComponent[]> pages = spigot.getPages();
        spigot.addPage(page("d"));
        assertThat(pages).hasSize(1);
        assertThat(BaseComponent.toPlainText(pages.get(0))).isEqualTo("c");
        assertThatThrownBy(() -> pages.remove(0)).isInstanceOf(UnsupportedOperationException.class);

        for (int i = 0; i < 110; i++) {
            spigot.addPage(page("p"));
        }
        assertThat(meta.getPageCount()).isEqualTo(100);

        assertThatThrownBy(() -> spigot.getPage(101)).hasMessage("Invalid page number");
        assertThatThrownBy(() -> spigot.setPage(0, red)).hasMessage("Invalid page number 0/100");

        spigot.setPages(new java.util.ArrayList<BaseComponent[]>());
        assertThat(meta.hasPages()).isFalse();
        draft.setItemMeta(meta);
        assertThat(snapshot(draft).set()).isEmpty();
    }

    private static BaseComponent[] page(String text) {
        return new BaseComponent[] {new TextComponent(text)};
    }

    private static void assertEvents(BaseComponent[] page) {
        BaseComponent found = find(page);
        assertThat(found).isNotNull();
        assertThat(found.getClickEvent().getValue()).isEqualTo("/spawn");
        assertThat(found.getHoverEvent().getContents()).hasSize(1);
    }

    private static BaseComponent find(BaseComponent[] components) {
        for (BaseComponent component : components) {
            if (component.getClickEvent() != null) {
                return component;
            }
            if (component.getExtra() != null) {
                BaseComponent found = find(component.getExtra().toArray(BaseComponent[]::new));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    @Test
    void aResolvedBookWithNoOtherContentStaysResolved() {
        ItemStack signed =
                stack(
                        new ItemSnapshot(
                                "minecraft:written_book",
                                1,
                                Map.of(
                                        "minecraft:written_book_content",
                                        "{author:\"A\",resolved:1b,title:{raw:\"T\"}}"),
                                Set.of(),
                                null));
        BookMeta meta = (BookMeta) signed.getItemMeta();
        meta.setTitle(null);
        meta.setAuthor(null);
        signed.setItemMeta(meta);

        assertThat(snapshot(signed).set().get("minecraft:written_book_content"))
                .contains("resolved:1b");
    }

    @Test
    void potionsKeepWhatTheyDoNotEdit() {
        ItemStack item =
                stack(
                        new ItemSnapshot(
                                "minecraft:potion",
                                1,
                                Map.of(
                                        "minecraft:potion_contents",
                                        "{custom_effects:[{duration:5,hidden_effect:{duration:9},"
                                                + "id:\"minecraft:speed\"}]}"),
                                Set.of(),
                                null));
        PotionMeta meta = (PotionMeta) item.getItemMeta();
        meta.setBasePotionType(PotionType.STRONG_SWIFTNESS);
        meta.setColor(Color.fromRGB(0x010203));
        assertThat(meta.addCustomEffect(new PotionEffect(PotionEffectType.POISON, 40, 2), false))
                .isTrue();
        assertThat(meta.addCustomEffect(new PotionEffect(PotionEffectType.POISON, 41, 2), false))
                .isFalse();
        assertThat(meta.setMainEffect(PotionEffectType.POISON)).isTrue();
        item.setItemMeta(meta);
        PotionMeta read = (PotionMeta) item.getItemMeta();
        assertThat(read.getBasePotionType()).isEqualTo(PotionType.STRONG_SWIFTNESS);
        assertThat(read.getBasePotionData().isUpgraded()).isTrue();
        assertThat(read.getColor().asRGB()).isEqualTo(0x010203);
        assertThat(read.getCustomEffects())
                .extracting(e -> e.getType().getKey().getKey())
                .containsExactly("poison", "speed");
        assertThat(snapshot(item).set().get("minecraft:potion_contents"))
                .contains("hidden_effect:{duration:9}");
    }

    @Test
    void fireworksBannersAndLeather() {
        FireworkEffect effect =
                FireworkEffect.builder()
                        .with(FireworkEffect.Type.BALL_LARGE)
                        .withColor(Color.RED)
                        .withFlicker()
                        .build();
        ItemStack rocket = stack("firework_rocket");
        FireworkMeta firework = (FireworkMeta) rocket.getItemMeta();
        assertThat(firework.hasPower()).isFalse();
        firework.setPower(2);
        firework.addEffect(effect);
        assertThat(firework.getEffects()).containsExactly(effect);
        assertThatThrownBy(() -> firework.setPower(256))
                .isInstanceOf(IllegalArgumentException.class);
        rocket.setItemMeta(firework);
        assertThat(snapshot(rocket).set().get("minecraft:fireworks"))
                .isEqualTo(
                        "{explosions:[{colors:[I;16711680],has_twinkle:1b,shape:\"large_ball\"}],"
                                + "flight_duration:2b}");

        ItemStack banner = stack("white_banner");
        BannerMeta patterns = (BannerMeta) banner.getItemMeta();
        patterns.addPattern(new Pattern(DyeColor.LIGHT_GRAY, PatternType.CREEPER));
        assertThat(patterns.getPattern(0).getColor()).isEqualTo(DyeColor.LIGHT_GRAY);
        assertThat(patterns.numberOfPatterns()).isOne();

        LeatherArmorMeta leather = (LeatherArmorMeta) stack("leather_boots").getItemMeta();
        assertThat(leather.getColor().asRGB()).isEqualTo(0xA06540);
        leather.setColor(Color.BLUE);
        assertThat(leather.getColor()).isEqualTo(Color.BLUE);

        ItemStack head = stack("player_head");
        assertThat(head.setItemMeta(leather)).isFalse();
        assertThat(snapshot(head).set()).isEmpty();
    }

    @Test
    void skullsAndTexturesShareTheProfileProperty() throws Exception {
        PlayerProfile profile = Bukkit.createProfile(new UUID(1, -2), "Skinned");
        PlayerTextures textures = profile.getTextures();
        assertThat(textures.isEmpty()).isTrue();
        var skin = URI.create("http://textures.minecraft.net/texture/abc").toURL();
        textures.setSkin(skin, PlayerTextures.SkinModel.SLIM);
        assertThat(profile.getProperties()).isEmpty();
        profile.setTextures(textures);
        assertThatThrownBy(() -> textures.setCape(URI.create("http://example.com/c").toURL()))
                .isInstanceOf(IllegalArgumentException.class);
        ProfileProperty property = profile.getProperties().iterator().next();
        assertThat(
                        new String(
                                Base64.getDecoder().decode(property.getValue()),
                                StandardCharsets.UTF_8))
                .contains("\"model\":\"slim\"")
                .doesNotContain("timestamp");
        assertThat(profile.getTextures().getSkin()).hasToString(skin.toString());

        ItemStack head = stack("player_head");
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setOwnerProfile(profile);
        head.setItemMeta(meta);
        SkullMeta read = (SkullMeta) head.getItemMeta();
        assertThat(read.getOwner()).isEqualTo("Skinned");
        assertThat(read.getPlayerProfile().getId()).isEqualTo(new UUID(1, -2));
        assertThat(read.getPlayerProfile().getTextures().getSkinModel())
                .isEqualTo(PlayerTextures.SkinModel.SLIM);
        assertThat(snapshot(head).set().get("minecraft:profile")).contains("id:[I;0,1,-1,-2]");

        PlayerTextures cleared = profile.getTextures();
        cleared.setSkin(null);
        profile.setTextures(cleared);
        assertThat(profile.getProperties()).isEmpty();
    }

    @Test
    void numberListsAreReadFromTheArraysASavedItemHolds() {
        ItemStack item =
                stack(
                        new ItemSnapshot(
                                "minecraft:stone",
                                1,
                                Map.of(
                                        "minecraft:custom_data",
                                        "{PublicBukkitValues:{\"test:b\":[B;1B,0B],"
                                                + "\"test:i\":[I;3],\"test:l\":[L;4L]}}"),
                                Set.of(),
                                null));
        PersistentDataContainer pdc = item.getItemMeta().getPersistentDataContainer();
        assertThat(pdc.get(key("b"), PersistentDataType.LIST.booleans()))
                .containsExactly(true, false);
        assertThat(pdc.get(key("b"), PersistentDataType.LIST.bytes()))
                .containsExactly((byte) 1, (byte) 0);
        assertThat(pdc.get(key("i"), PersistentDataType.LIST.integers())).containsExactly(3);
        assertThat(pdc.get(key("l"), PersistentDataType.LIST.longs())).containsExactly(4L);
        assertThat(pdc.has(key("i"), PersistentDataType.LIST.longs())).isFalse();
    }

    @Test
    void amplifiersAreUnsignedAndNonFiniteNumbersStayNumbers() {
        ItemStack potion = stack("potion");
        potion.editMeta(
                PotionMeta.class,
                m -> {
                    m.addCustomEffect(new PotionEffect(PotionEffectType.SPEED, 5, 200), true);
                    m.getPersistentDataContainer()
                            .set(key("nan"), PersistentDataType.DOUBLE, Double.NaN);
                });
        PotionMeta read = (PotionMeta) potion.getItemMeta();
        assertThat(read.getCustomEffects())
                .extracting(PotionEffect::getAmplifier)
                .containsExactly(200);
        assertThat(read.getPersistentDataContainer().get(key("nan"), PersistentDataType.DOUBLE))
                .isNaN();
    }

    @Test
    void writtenBooksGetATitleOnlyOnTheItem() {
        ItemStack item = stack("written_book");
        BookMeta meta = (BookMeta) item.getItemMeta();
        meta.setAuthor("a");
        assertThat(meta.hasTitle()).isFalse();
        item.setItemMeta(meta);
        assertThat(((BookMeta) item.getItemMeta()).getTitle()).isEmpty();
    }

    @Test
    void blockDataFollowsSetTypeButNotTheMetaOntoAnotherType() {
        ItemSnapshot filled =
                new ItemSnapshot(
                        "minecraft:shulker_box",
                        1,
                        Map.of(
                                "minecraft:container", "[]",
                                "minecraft:lock", "\"k\"",
                                "minecraft:block_entity_data", "{id:\"minecraft:shulker_box\"}"),
                        Set.of(),
                        null);
        ItemStack retyped = stack(filled);
        retyped.setType(org.bukkit.Material.RED_SHULKER_BOX);
        assertThat(snapshot(retyped).set()).hasSize(3);
        retyped.setType(org.bukkit.Material.STONE);
        assertThat(snapshot(retyped).set())
                .containsOnlyKeys("minecraft:container", "minecraft:lock");

        ItemMeta meta = stack(filled).getItemMeta();
        ItemStack same = stack("shulker_box");
        same.setItemMeta(meta);
        assertThat(snapshot(same).set()).hasSize(3);
        ItemStack other = stack("red_shulker_box");
        other.setItemMeta(meta);
        assertThat(snapshot(other).set()).isEmpty();
        other.setItemMeta(Bukkit.getItemFactory().asMetaFor(meta, org.bukkit.Material.FURNACE));
        assertThat(snapshot(other).set()).isEmpty();
    }

    @Test
    void metasSurviveYamlWithTheirSubtype() throws Exception {
        ItemStack item = stack("potion");
        item.editMeta(PotionMeta.class, m -> m.setBasePotionType(PotionType.SWIFTNESS));
        YamlConfiguration out = new YamlConfiguration();
        out.set("meta", item.getItemMeta());
        YamlConfiguration in = new YamlConfiguration();
        in.loadFromString(out.saveToString());
        assertThat(in.get("meta")).isInstanceOf(PotionMeta.class).isEqualTo(item.getItemMeta());
    }

    @Test
    void everyFlagHidesItsComponentAndKeepsTheRestOfIt() {
        ItemStack item =
                stack(
                        new ItemSnapshot(
                                "minecraft:leather_boots",
                                1,
                                Map.of(
                                        "minecraft:enchantments",
                                        "{levels:{\"minecraft:sharpness\":2}}",
                                        "minecraft:attribute_modifiers",
                                        "[{type:\"a\",id:\"b:c\",amount:1.0d,"
                                                + "operation:\"add_value\"}]",
                                        "minecraft:unbreakable",
                                        "{}",
                                        "minecraft:can_break",
                                        "{blocks:\"minecraft:stone\"}",
                                        "minecraft:can_place_on",
                                        "{predicates:[{blocks:\"minecraft:dirt\"}]}",
                                        "minecraft:dyed_color",
                                        "255",
                                        "minecraft:trim",
                                        "{material:\"minecraft:iron\",pattern:\"minecraft:coast\"}",
                                        "minecraft:stored_enchantments",
                                        "{levels:{\"minecraft:mending\":1}}"),
                                Set.of(),
                                null));
        ItemMeta meta = item.getItemMeta();
        assertThat(meta.getItemFlags()).isEmpty();
        meta.addItemFlags(ItemFlag.values());
        assertThat(meta.getItemFlags()).containsExactlyInAnyOrder(ItemFlag.values());
        item.setItemMeta(meta);

        Map<String, String> set = snapshot(item).set();
        assertThat(set)
                .containsKey("minecraft:hide_additional_tooltip")
                .hasSize(9)
                .allSatisfy((component, snbt) -> {
                    if (!component.equals("minecraft:hide_additional_tooltip")) {
                        assertThat(snbt).contains("show_in_tooltip:0b");
                    }
                });
        assertThat(set.get("minecraft:attribute_modifiers")).contains("modifiers:[", "amount");
        assertThat(set.get("minecraft:dyed_color")).contains("rgb:255");
        assertThat(set.get("minecraft:can_break")).contains("predicates:[{", "minecraft:stone");
        assertThat(set.get("minecraft:enchantments")).contains("minecraft:sharpness");
        ItemMeta read = item.getItemMeta();
        assertThat(read.getItemFlags()).containsExactlyInAnyOrder(ItemFlag.values());

        read.removeItemFlags(ItemFlag.values());
        item.setItemMeta(read);
        assertThat(item.getItemMeta().getItemFlags()).isEmpty();
        assertThat(snapshot(item).set().get("minecraft:trim"))
                .contains("minecraft:coast")
                .doesNotContain("show_in_tooltip");
        assertThat(((LeatherArmorMeta) item.getItemMeta()).getColor())
                .isEqualTo(Color.fromRGB(255));
    }

    @Test
    void anEmptyShortFormIsWidenedBeforeItIsHidden() {
        ItemStack item =
                stack(
                        new ItemSnapshot(
                                "minecraft:stick",
                                1,
                                Map.of(
                                        "minecraft:enchantments", "{}",
                                        "minecraft:stored_enchantments", "{}",
                                        "minecraft:can_break", "{}",
                                        "minecraft:can_place_on", "{}"),
                                Set.of(),
                                null));
        ItemMeta meta = item.getItemMeta();
        meta.addItemFlags(
                ItemFlag.HIDE_ENCHANTS,
                ItemFlag.HIDE_STORED_ENCHANTS,
                ItemFlag.HIDE_DESTROYS,
                ItemFlag.HIDE_PLACED_ON);
        item.setItemMeta(meta);

        Map<String, String> set = snapshot(item).set();
        for (String component : List.of("enchantments", "stored_enchantments")) {
            assertThat(set.get("minecraft:" + component))
                    .contains("levels:{}", "show_in_tooltip:0b");
        }
        for (String component : List.of("can_break", "can_place_on")) {
            assertThat(set.get("minecraft:" + component))
                    .contains("predicates:[{}]", "show_in_tooltip:0b");
        }
        assertThat(item.getItemMeta().getItemFlags()).hasSize(4);
    }

    @Test
    void aFlagWithoutItsComponentStaysOnTheMetaUntilTheComponentExists() throws Exception {
        ItemStack item = stack("diamond_sword");
        ItemMeta meta = item.getItemMeta();
        meta.addItemFlags(
                ItemFlag.HIDE_ATTRIBUTES, ItemFlag.HIDE_UNBREAKABLE, ItemFlag.HIDE_ENCHANTS);
        assertThat(meta.hasItemFlag(ItemFlag.HIDE_UNBREAKABLE)).isTrue();
        assertThat(meta.isUnbreakable()).isFalse();
        assertThat(meta.clone()).isEqualTo(meta).isNotEqualTo(item.getItemMeta());
        assertThat(Bukkit.getItemFactory().asMetaFor(meta, Material.STICK).getItemFlags())
                .hasSize(3);

        YamlConfiguration out = new YamlConfiguration();
        out.set("meta", meta);
        YamlConfiguration in = new YamlConfiguration();
        in.loadFromString(out.saveToString());
        assertThat(in.get("meta")).isEqualTo(meta);

        item.setItemMeta(meta);
        assertThat(snapshot(item).set()).isEmpty();

        meta.addEnchant(Enchantment.SHARPNESS, 1, true);
        meta.setUnbreakable(true);
        item.setItemMeta(meta);
        assertThat(snapshot(item).set().get("minecraft:enchantments"))
                .contains("show_in_tooltip:0b");
        assertThat(item.getItemMeta().getItemFlags())
                .containsExactlyInAnyOrder(ItemFlag.HIDE_UNBREAKABLE, ItemFlag.HIDE_ENCHANTS);

        meta.removeEnchant(Enchantment.SHARPNESS);
        meta.setUnbreakable(false);
        assertThat(meta.getItemFlags()).hasSize(3);
        meta.addEnchant(Enchantment.SHARPNESS, 2, true);
        item.setItemMeta(meta);
        assertThat(item.getItemMeta().hasItemFlag(ItemFlag.HIDE_ENCHANTS)).isTrue();
    }

    // --- the effects of a potion type (Amendment A) ---------------------------------------------

    private static PotionType.InternalPotionData potionData(String key) {
        return Bukkit.getUnsafe().getInternalPotionData(NamespacedKey.minecraft(key));
    }

    @Test
    void potionEffectsFollowTheRegistryInOrderAndAreUnmodifiable() {
        var data = potionData("strong_turtle_master");

        assertThat(data.getPotionEffects())
                .containsExactly(
                        new PotionEffect(PotionEffectType.SLOWNESS, 400, 5, false, true, true),
                        new PotionEffect(PotionEffectType.RESISTANCE, 400, 3, false, true, true));
        assertThatThrownBy(() -> data.getPotionEffects().clear())
                .isInstanceOf(UnsupportedOperationException.class);
        assertThat(data.getEffectType()).isEqualTo(PotionEffectType.SLOWNESS);
        assertThat(data.isInstant()).isFalse();
        assertThat(potionData("luck").getPotionEffects().get(0).isInfinite()).isTrue();
        assertThat(PotionType.LONG_SWIFTNESS.getPotionEffects())
                .containsExactly(
                        new PotionEffect(PotionEffectType.SPEED, 9600, 0, false, true, true));
    }

    @Test
    void aPotionWithoutEffectsHasNoEffectType() {
        var data = potionData("water");

        assertThat(data.getPotionEffects()).isEmpty();
        assertThat(data.getEffectType()).isNull();
        assertThat(data.isInstant()).isFalse();
    }

    @Test
    void aPotionIsInstantWhenAnyOfItsEffectsIs() {
        assertThat(potionData("strong_healing").isInstant()).isTrue();
        assertThat(potionData("mundane").isInstant()).isTrue();
    }

    @Test
    void theRegistryIsReadWhenFirstNeededAndOnlyASuccessIsKept() {
        bridge.items.potionReads.clear();
        var data = potionData("long_swiftness");
        assertThat(data.isExtendable()).isFalse();
        assertThat(bridge.items.potionReads).isEmpty();
        data.getPotionEffects();
        data.getEffectType();
        data.isInstant();
        assertThat(bridge.items.potionReads).containsExactly("minecraft:long_swiftness");

        bridge.items.potionReads.clear();
        var missing = potionData("thick");
        assertThatThrownBy(missing::getPotionEffects).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(missing::getEffectType).isInstanceOf(NoSuchElementException.class);
        assertThatThrownBy(missing::isInstant).isInstanceOf(NoSuchElementException.class);
        assertThat(bridge.items.potionReads).hasSize(3);
    }
}
