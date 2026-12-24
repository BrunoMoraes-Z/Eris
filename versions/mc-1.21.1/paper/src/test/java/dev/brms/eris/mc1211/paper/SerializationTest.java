// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * What a plugin writes with {@code YamlConfiguration.set} must carry Paper's type names and load
 * again, whatever object of Eris it hands in.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings("deprecation")
class SerializationTest {

    private static final Pattern TYPE = Pattern.compile("==: (.+)");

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

    private static String save(Object value) {
        YamlConfiguration config = new YamlConfiguration();
        config.set("value", value);
        return config.saveToString();
    }

    private static List<String> types(String yaml) {
        Matcher matcher = TYPE.matcher(yaml);
        return matcher.results().map(r -> r.group(1)).toList();
    }

    private static Object load(String yaml) throws InvalidConfigurationException {
        YamlConfiguration config = new YamlConfiguration();
        config.loadFromString(yaml);
        return config.get("value");
    }

    private ItemStack slotRead() {
        Player player = Bukkit.getPlayer(bridge.connect("saver").uuid());
        ItemStack stack = new ItemStack(Material.DIAMOND_SWORD);
        stack.editMeta(meta -> meta.setDisplayName("Blade"));
        player.getInventory().setItem(0, stack);
        return player.getInventory().getItem(0);
    }

    // Written verbatim by the build before this fix (a slot mirror); the others differ in the name.
    private static String oldStack(String type) {
        return """
        value:
          ==: %s
          v: 3955
          type: DIAMOND_SWORD
          meta:
            ==: ItemMeta
            meta-type: UNSPECIFIC
            eris-type: minecraft:diamond_sword
            eris-components:
              minecraft:custom_name: '''"Blade"'''
            eris-removed: []
        """
                .formatted(type);
    }

    @Test
    void stacksFromTheServerAreSavedUnderPapersNameAndLoad() throws Exception {
        ItemStack mirror = slotRead();
        for (ItemStack stack : List.of(mirror, mirror.clone(), new ItemStack(Material.STICK, 3))) {
            String yaml = save(stack);

            assertThat(types(yaml).get(0)).as(yaml).isEqualTo("org.bukkit.inventory.ItemStack");
            assertThat(load(yaml)).isEqualTo(stack);
        }
        assertThat(types(save(mirror)))
                .containsExactly("org.bukkit.inventory.ItemStack", "ItemMeta");
        assertThat(types(save(mirror.getItemMeta()))).containsExactly("ItemMeta");
    }

    @Test
    void stacksWrittenUnderTheOldClassNamesStillLoad() throws Exception {
        for (String old :
                List.of(
                        "dev.brms.eris.mc1211.paper.ErisObjects$1",
                        "dev.brms.eris.mc1211.paper.ErisObjects$2",
                        "org.bukkit.craftbukkit.inventory.CraftItemStack")) {
            ItemStack loaded = (ItemStack) load(oldStack(old));

            assertThat(loaded.getType()).as(old).isEqualTo(Material.DIAMOND_SWORD);
            assertThat(loaded.getItemMeta().getDisplayName()).as(old).isEqualTo("Blade");
            assertThat(types(save(loaded)).get(0)).isEqualTo("org.bukkit.inventory.ItemStack");
        }
    }

    @Test
    void playersAndProfilesUsePapersNamesAndLoad() throws Exception {
        Player online = Bukkit.getPlayer(bridge.connect("keeper").uuid());
        assertThat(types(save(online))).containsExactly("Player");
        assertThat(load(save(online))).isEqualTo(online);

        UUID id = UUID.fromString("00000000-0000-0000-0000-00000000abcd");
        OfflinePlayer offline = Bukkit.getOfflinePlayer(id);
        assertThat(types(save(offline))).containsExactly("Player");
        assertThat(load(save(offline))).isEqualTo(offline);

        PlayerProfile profile = Bukkit.createProfile(id, "Notch");
        profile.setProperty(new ProfileProperty("textures", "abc", "sig"));
        assertThat(types(save(profile))).containsExactly("PlayerProfile");
        assertThat(load(save(profile))).isEqualTo(profile);

        for (String old :
                List.of(
                        "dev.brms.eris.mc1211.paper.ErisPlayer",
                        "org.bukkit.craftbukkit.entity.CraftPlayer")) {
            assertThat(load("value:\n  ==: " + old + "\n  name: keeper\n")).isEqualTo(online);
        }
        assertThat(
                        load(
                                "value:\n  ==: dev.brms.eris.mc1211.paper.ErisOfflinePlayer\n"
                                        + "  UUID: "
                                        + id
                                        + "\n"))
                .isEqualTo(offline);
        assertThat(
                        load(
                                "value:\n  ==: dev.brms.eris.mc1211.paper.ErisPlayerProfile\n"
                                        + "  uniqueId: "
                                        + id
                                        + "\n  name: Notch\n"))
                .isEqualTo(Bukkit.createProfile(id, "Notch"));
    }

    @Test
    void noClassOfTheBindingIsSavedUnderItsOwnName() throws Exception {
        assertThat(SerializableClasses.leaks(ErisItemStack.class)).isEmpty();
    }
}
