// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.brms.eris.bridge.ItemSnapshot;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.meta.SkullMeta;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a plugin may put into a head: the game cannot encode a profile name outside its player name
 * rule, nor send more than 16 properties (see {@code SkullProfileGameTests}).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class SkullProfileTest {

    private static final String[] BAD_NAMES = {"Two Words", "Jos\u00e9", "tab\there", "\u00a7cRed"};

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        Files.createDirectories(tmp.resolve("plugins")),
                        System.getLogger("eris-test"));
        bridge.items.add("minecraft:player_head", 64, 0, null);
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private static ItemStack head() {
        return ((ErisServer) Bukkit.getServer())
                .items()
                .stack(ItemSnapshot.of("minecraft:player_head", 1));
    }

    private static SkullMeta meta() {
        return (SkullMeta) head().getItemMeta();
    }

    private static PlayerProfile profile(int properties) {
        PlayerProfile profile = Bukkit.createProfile(new UUID(3, 4), "Holder");
        for (int i = 0; i < properties; i++) {
            profile.setProperty(new ProfileProperty("p" + i, "v"));
        }
        return profile;
    }

    @Test
    void setOwnerRefusesANameTheGameCannotEncodeAndKeepsTheOwner() {
        SkullMeta meta = meta();
        assertThat(meta.setOwner("Before")).isTrue();
        for (String name : BAD_NAMES) {
            assertThat(meta.setOwner(name)).as(name).isFalse();
        }
        assertThat(meta.setOwner("x".repeat(17))).isFalse();
        assertThat(meta.getOwner()).isEqualTo("Before");
        assertThat(meta.setOwner("x".repeat(16))).isTrue();
        assertThat(meta.setOwner("")).isTrue();
        assertThat(meta.setOwner(null)).isTrue();
        assertThat(meta.hasOwner()).isFalse();
    }

    @Test
    void anOfflinePlayerWithSuchANameKeepsItsIdOnly() {
        OfflinePlayer offline = Bukkit.getOfflinePlayer("Two Words");
        SkullMeta meta = meta();
        meta.setOwningPlayer(offline);
        assertThat(meta.getOwner()).isEmpty();
        assertThat(meta.getPlayerProfile().getId()).isEqualTo(offline.getUniqueId());
    }

    @Test
    void anOnlinePlayerWithSuchANameKeepsItsIdOnly() {
        bridge.connect("Fake Miner");
        SkullMeta meta = meta();
        meta.setOwningPlayer(Bukkit.getPlayerExact("Fake Miner"));
        assertThat(meta.getOwner()).isEmpty();
        assertThat(meta.getPlayerProfile().getId())
                .isEqualTo(Bukkit.getPlayerExact("Fake Miner").getUniqueId());
    }

    @Test
    void aProfileHoldsSixteenPropertiesAsInPaper() {
        PlayerProfile full = profile(16);
        full.setProperty(new ProfileProperty("p3", "replaced"));
        full.getProperties().add(new ProfileProperty("p4", "replaced"));
        assertThatThrownBy(() -> full.setProperty(new ProfileProperty("more", "v")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Cannot add more than 16 properties to a profile");
        assertThatThrownBy(() -> full.getProperties().add(new ProfileProperty("more", "v")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(full.getProperties()).hasSize(16);

        SkullMeta meta = meta();
        meta.setPlayerProfile(full);
        assertThat(meta.getPlayerProfile().getProperties()).hasSize(16);
    }

    @Test
    void anExistingHeadWithMorePropertiesStillReadsButIsNotWrittenAgain() {
        StringBuilder properties = new StringBuilder();
        for (int i = 0; i < 17; i++) {
            properties.append(i == 0 ? "" : ",").append("{name:\"p" + i + "\",value:\"v\"}");
        }
        ItemStack head =
                ((ErisServer) Bukkit.getServer())
                        .items()
                        .stack(
                                new ItemSnapshot(
                                        "minecraft:player_head",
                                        1,
                                        java.util.Map.of(
                                                "minecraft:profile",
                                                "{name:\"Old\",properties:[" + properties + "]}"),
                                        java.util.Set.of(),
                                        null));
        PlayerProfile read = ((SkullMeta) head.getItemMeta()).getPlayerProfile();
        assertThat(read.getProperties()).hasSize(17);

        SkullMeta target = meta();
        assertThatThrownBy(() -> target.setPlayerProfile(read))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> target.setOwnerProfile(read))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(target.hasOwner()).isFalse();
    }

    @Test
    void anOwnerProfileNeedsANameAnIdOrTextures() {
        SkullMeta meta = meta();
        PlayerProfile empty = Bukkit.createProfile((UUID) null, "x");
        empty.setName(null);
        assertThatThrownBy(() -> meta.setOwnerProfile(empty))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The skull profile is missing a name or textures!");
        assertThat(meta.hasOwner()).isFalse();
    }

    /** A Paper file of a head, with {@code owner} as the text after {@code skull-owner:}. */
    private static String paperHead(String owner) {
        ItemStack head = head();
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setDisplayName("kept");
        head.setItemMeta(meta);
        YamlConfiguration saved = new YamlConfiguration();
        saved.set("item", head);
        String text =
                saved.saveToString()
                        .replace(
                                "meta-type: UNSPECIFIC\n",
                                "meta-type: SKULL\n    skull-owner:" + owner + "\n");
        assertThat(text).contains("skull-owner:");
        return text;
    }

    /** The YAML of a profile, indented to stand as the value of {@code skull-owner}. */
    private static String nested(PlayerProfile profile) {
        YamlConfiguration yaml = new YamlConfiguration();
        yaml.set("p", profile);
        String text = yaml.saveToString().stripTrailing();
        return text.substring("p:".length()).replace("\n", "\n    ");
    }

    private static ItemStack load(String text) throws Exception {
        YamlConfiguration loaded = new YamlConfiguration();
        loaded.loadFromString(text);
        return loaded.getItemStack("item");
    }

    private static String save(ItemStack item) {
        YamlConfiguration saved = new YamlConfiguration();
        saved.set("item", item);
        return saved.saveToString();
    }

    /** Loads, saves, loads and saves: the head has no owner, the saved data is still there. */
    private static String roundTrip(String text) throws Exception {
        ItemStack first = load(text);
        SkullMeta meta = (SkullMeta) first.getItemMeta();
        assertThat(meta.getDisplayName()).isEqualTo("kept");
        assertThat(meta.hasOwner()).isFalse();
        // A plugin's own change, as before it saves.
        meta.setLore(java.util.List.of("touched"));
        first.setItemMeta(meta);
        ItemStack second = load(save(first));
        assertThat(second.getItemMeta().getDisplayName()).isEqualTo("kept");
        assertThat(((SkullMeta) second.getItemMeta()).hasOwner()).isFalse();
        return save(second);
    }

    @Test
    void aSavedOwnerNameTheGameCannotEncodeIsKept() throws Exception {
        assertThat(roundTrip(paperHead(" Two Words"))).contains("skull-owner: Two Words");
    }

    @Test
    void aSavedOwnerWithSeventeenPropertiesIsKept() throws Exception {
        java.util.List<Object> properties = new java.util.ArrayList<>();
        for (int i = 0; i < 17; i++) {
            properties.add(java.util.Map.of("name", "p" + i, "value", "v" + i));
        }
        PlayerProfile crowded =
                ErisPlayerProfile.deserialize(
                        java.util.Map.of("name", "Crowd", "properties", properties));
        String again = roundTrip(paperHead(nested(crowded)));
        assertThat(again).contains("skull-owner:").contains("Crowd");
        for (int i = 0; i < 17; i++) {
            assertThat(again).contains("v" + i);
        }
    }

    @Test
    void aSavedProfileWithoutNameIdOrTexturesIsStillTheOwner() throws Exception {
        PlayerProfile bare =
                ErisPlayerProfile.deserialize(
                        java.util.Map.of(
                                "properties",
                                java.util.List.of(java.util.Map.of("name", "o", "value", "v"))));
        SkullMeta meta = (SkullMeta) load(paperHead(nested(bare))).getItemMeta();
        assertThat(meta.hasOwner()).isTrue();
    }

    @Test
    void anEmptySavedOwnerIsNoOwnerNamedNull() throws Exception {
        SkullMeta meta = (SkullMeta) load(paperHead("")).getItemMeta();
        assertThat(meta.getDisplayName()).isEqualTo("kept");
        assertThat(meta.hasOwner()).isFalse();
    }
}
