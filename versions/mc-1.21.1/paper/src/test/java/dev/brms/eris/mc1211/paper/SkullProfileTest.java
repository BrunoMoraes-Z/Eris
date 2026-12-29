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

    @Test
    void aLegacySavedOwnerTheGameCannotEncodeIsLeftOffAndTheItemStays() throws Exception {
        ItemStack head = head();
        SkullMeta meta = (SkullMeta) head.getItemMeta();
        meta.setDisplayName("kept");
        head.setItemMeta(meta);
        YamlConfiguration saved = new YamlConfiguration();
        saved.set("item", head);
        // Paper wrote the owner of a head as a plain name before profiles.
        String legacy =
                saved.saveToString()
                        .replace(
                                "meta-type: UNSPECIFIC\n",
                                "meta-type: SKULL\n    skull-owner: Two Words\n");
        assertThat(legacy).contains("skull-owner: Two Words");
        YamlConfiguration loaded = new YamlConfiguration();
        loaded.loadFromString(legacy);

        ItemStack read = loaded.getItemStack("item");
        assertThat(read).isNotNull();
        SkullMeta result = (SkullMeta) read.getItemMeta();
        assertThat(result.getDisplayName()).isEqualTo("kept");
        assertThat(result.hasOwner()).isFalse();
    }
}
