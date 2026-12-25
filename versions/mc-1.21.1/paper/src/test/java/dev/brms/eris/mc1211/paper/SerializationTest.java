// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.profile.PlayerProfile;
import com.destroystokyo.paper.profile.ProfileProperty;
import dev.brms.eris.bridge.DeathDrops;
import dev.brms.eris.bridge.ItemSnapshot;
import dev.brms.eris.bridge.PlayerDeath;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.OfflinePlayer;
import org.bukkit.configuration.InvalidConfigurationException;
import org.bukkit.configuration.file.YamlConfiguration;
import org.bukkit.entity.Player;
import org.bukkit.event.EventPriority;
import org.bukkit.event.HandlerList;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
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

    private static final PersistentDataType<String, String> STRING = PersistentDataType.STRING;

    private static final Pattern TYPE = Pattern.compile("==: (.+)");

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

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
                        "dev.brms.eris.mc1211.paper.ErisObjects$3",
                        "dev.brms.eris.mc1211.paper.CraftFacade$1",
                        "dev.brms.eris.mc1211.paper.CraftFacade$2",
                        "dev.brms.eris.mc1211.paper.CraftFacade$3",
                        "org.bukkit.craftbukkit.inventory.CraftItemStack")) {
            ItemStack loaded = (ItemStack) load(oldStack(old));

            assertThat(loaded.getType()).as(old).isEqualTo(Material.DIAMOND_SWORD);
            assertThat(loaded.getItemMeta().getDisplayName()).as(old).isEqualTo("Blade");
            assertThat(types(save(loaded)).get(0)).isEqualTo("org.bukkit.inventory.ItemStack");
        }
    }

    /** The resource was written by main at b543ff08, before this fix. */
    @Test
    void aFileWrittenByAnEarlierBuildLoads() throws Exception {
        YamlConfiguration config = new YamlConfiguration();
        String file;
        try (InputStream in = getClass().getResourceAsStream("/saved/stacks-b543ff08.yml")) {
            file = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(types(file))
                .contains(
                        "dev.brms.eris.mc1211.paper.ErisObjects$1",
                        "dev.brms.eris.mc1211.paper.ErisObjects$2",
                        "dev.brms.eris.mc1211.paper.ErisObjects$3");

        config.loadFromString(file);

        assertThat(config.getItemStack("detached").getAmount()).isEqualTo(3);
        assertThat(config.getItemStack("slot").getItemMeta().getDisplayName()).isEqualTo("Slot");
        assertThat(config.getItemStack("clone")).isEqualTo(config.getItemStack("slot"));
        assertThat(config.getItemStack("drop").getType()).isEqualTo(Material.DIAMOND);
        assertThat(config.getItemStack("drop").getAmount()).isEqualTo(5);
        assertThat(types(config.saveToString()))
                .containsOnly("org.bukkit.inventory.ItemStack", "ItemMeta");
    }

    /** The resource was written by an unmodified build of b6e31772, after ADR-049. */
    @Test
    void aFileWrittenByABuildAfterAdr049Loads() throws Exception {
        Player online = Bukkit.getPlayer(bridge.connect("keeper").uuid());
        UUID id = UUID.fromString("00000000-0000-0000-0000-00000000abcd");
        String file;
        try (InputStream in = getClass().getResourceAsStream("/saved/stacks-b6e31772.yml")) {
            file = new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(types(file))
                .contains(
                        "dev.brms.eris.mc1211.paper.ErisObjects$1",
                        "dev.brms.eris.mc1211.paper.ErisObjects$2",
                        "dev.brms.eris.mc1211.paper.ErisPlayer",
                        "dev.brms.eris.mc1211.paper.ErisOfflinePlayer",
                        "dev.brms.eris.mc1211.paper.ErisPlayerProfile");
        YamlConfiguration config = new YamlConfiguration();

        config.loadFromString(file);

        assertThat(config.getItemStack("slot").getItemMeta().getDisplayName()).isEqualTo("Slot");
        assertThat(config.getItemStack("clone")).isEqualTo(config.getItemStack("slot"));
        assertThat(config.getItemStack("made").getAmount()).isEqualTo(3);
        ItemStack mod = config.getItemStack("mod");
        assertThat(mod.getAmount()).isEqualTo(2);
        assertThat(((ErisItemMeta) mod.getItemMeta()).data().typeKey()).isEqualTo(FakeItems.MODDED);
        assertThat(config.get("online")).isEqualTo(online);
        assertThat(config.get("offline")).isEqualTo(Bukkit.getOfflinePlayer(id));
        assertThat(config.get("profile")).isEqualTo(Bukkit.createProfile(id, "Notch"));
        assertThat(types(config.saveToString()))
                .containsOnly(
                        "org.bukkit.inventory.ItemStack", "ItemMeta", "Player", "PlayerProfile");
    }

    /** SnakeYAML writes such strings as {@code !!binary}, or breaks a line at U+0085. */
    @Test
    void charactersYamlCannotWriteAsTextSurvive() throws Exception {
        NamespacedKey id = NamespacedKey.fromString("shop:id");
        for (String odd : List.of("a\u0001b", "a\u0085b", "a\u007fb", "a\ufeffb", "a\u2028b")) {
            ItemStack stack = new ItemStack(Material.DIAMOND_SWORD);
            stack.editMeta(
                    meta -> {
                        meta.setDisplayName("Blade");
                        meta.getPersistentDataContainer().set(id, STRING, odd);
                    });

            ItemStack loaded = (ItemStack) load(save(stack));
            ItemStack again = (ItemStack) load(save(loaded));

            assertThat(again.getItemMeta().getPersistentDataContainer().get(id, STRING))
                    .as("U+%04X", (int) odd.charAt(1))
                    .isEqualTo(odd);
            assertThat(again).isEqualTo(stack);

            PlayerProfile profile = Bukkit.createProfile(UUID.randomUUID(), "Notch");
            profile.setProperty(new ProfileProperty("note", odd));
            assertThat(load(save(load(save(profile))))).isEqualTo(profile);
        }
    }

    /** As a build before this fix wrote it; such a file loads until a build re-saves it. */
    @Test
    void aBinaryComponentOfAnOldFileLoads() throws Exception {
        String data = "{PublicBukkitValues:{\"shop:id\":\"a\u0001b\"}}";
        ItemStack loaded =
                (ItemStack)
                        load(
                                """
                                value:
                                  ==: dev.brms.eris.mc1211.paper.ErisObjects$1
                                  v: 3955
                                  type: DIAMOND_SWORD
                                  meta:
                                    ==: ItemMeta
                                    meta-type: UNSPECIFIC
                                    eris-type: minecraft:diamond_sword
                                    eris-components:
                                      minecraft:custom_data: !!binary |-
                                        %s
                                    eris-removed: []
                                """
                                        .formatted(
                                                Base64.getEncoder()
                                                        .encodeToString(
                                                                data.getBytes(
                                                                        StandardCharsets.UTF_8))));

        assertThat(((ErisItemMeta) loaded.getItemMeta()).data().set())
                .containsEntry("minecraft:custom_data", data);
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
                        "org.bukkit.craftbukkit.entity.CraftPlayer",
                        "org.bukkit.craftbukkit.entity.CraftHumanEntity$Delegate")) {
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
    void stacksOfADeathAreSavedUnderPapersNameAndLoad() throws Exception {
        FakeBridge.FakePlayer fake = new FakeBridge.FakePlayer("Probe");
        fake.game = bridge;
        ItemSnapshot diamonds = ItemSnapshot.of("minecraft:diamond", 5);
        fake.inventory().set(0, diamonds);
        List<String> saved = new ArrayList<>();
        Listener listener = new Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        PlayerDeathEvent.class,
                        listener,
                        EventPriority.NORMAL,
                        (l, event) -> {
                            PlayerDeathEvent death = (PlayerDeathEvent) event;
                            saved.add(save(death.getDrops().get(0)));
                            saved.add(save(death.getEntity().getInventory().getItem(0)));
                        },
                        Bukkit.getPluginManager().getPlugin("Hello"));
        try {
            bridge.playerDeath.fire(
                    new PlayerDeath(
                            fake,
                            "minecraft:fall",
                            Optional.empty(),
                            new DeathDrops(1, index -> diamonds),
                            false));
        } finally {
            HandlerList.unregisterAll(listener);
        }

        assertThat(saved).hasSize(2);
        for (String yaml : saved) {
            assertThat(types(yaml)).containsExactly("org.bukkit.inventory.ItemStack");
            assertThat(((ItemStack) load(yaml)).getType()).isEqualTo(Material.DIAMOND);
        }
    }

    @Test
    void noClassOfTheBindingIsSavedUnderItsOwnName() throws Exception {
        assertThat(SerializableClasses.leaks(ErisItemStack.class)).isEmpty();
    }
}
