// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.destroystokyo.paper.Title;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.sound.SoundStop;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.title.TitlePart;
import net.md_5.bungee.api.ChatMessageType;
import net.md_5.bungee.api.chat.BaseComponent;
import net.md_5.bungee.api.chat.TextComponent;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.SoundCategory;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/** ADR-056 against a fake bridge: action bar, titles, sounds, tab list texts, server audience. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@SuppressWarnings({"deprecation", "removal"})
class PlayerAudienceTest {

    private static final String KEY = "minecraft:entity.player.levelup";

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private int players;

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

    private record Joined(FakeBridge.FakePlayer fake, Player player) {}

    private Joined join() {
        FakeBridge.FakePlayer fake = bridge.connect("Audience" + players++);
        return new Joined(fake, Bukkit.getPlayer(fake.uuid()));
    }

    private static String json(Component component) {
        return GsonComponentSerializer.gson().serialize(component);
    }

    private static Component text(String content) {
        return Component.text(content);
    }

    private static BaseComponent bungee(String content) {
        return new TextComponent(content);
    }

    private static String bungeeJson(String content) {
        return net.md_5.bungee.chat.ComponentSerializer.toString(bungee(content));
    }

    private void offThread(Runnable call) throws InterruptedException {
        List<Throwable> failures = new ArrayList<>();
        Thread thread = new Thread(call);
        thread.setUncaughtExceptionHandler((t, e) -> failures.add(e));
        thread.start();
        thread.join();
        assertThat(failures).isEmpty();
    }

    @Test
    void tabTextsSetInTheLoginEventAreKeptAndSentWithTheNextCall() {
        var plugin = Bukkit.getPluginManager().getPlugin("Hello");
        var marker = new org.bukkit.event.Listener() {};
        Bukkit.getPluginManager()
                .registerEvent(
                        org.bukkit.event.player.PlayerLoginEvent.class,
                        marker,
                        org.bukkit.event.EventPriority.NORMAL,
                        (listener, event) ->
                                ((org.bukkit.event.player.PlayerLoginEvent) event)
                                        .getPlayer()
                                        .sendPlayerListHeaderAndFooter(text("h"), text("f")),
                        plugin);
        try {
            FakeBridge.FakePlayer fake = new FakeBridge.FakePlayer("AudienceLogin");
            fake.game = bridge;
            bridge.login.fire(
                    new dev.brms.eris.bridge.PlayerLogin(
                            fake,
                            java.net.InetAddress.getLoopbackAddress(),
                            "",
                            dev.brms.eris.bridge.LoginResult.ALLOWED,
                            ""));
            assertThat(fake.tabHeader).as("no connection yet").isNull();
            bridge.online.add(fake);
            bridge.join.fire(new dev.brms.eris.bridge.PlayerJoin(fake));
            assertThat(fake.tabHeader).as("join sends nothing, as on Paper").isNull();
            Player player = Bukkit.getPlayer(fake.uuid());
            assertThat(player.playerListHeader()).isEqualTo(text("h"));
            player.sendPlayerListFooter(text("f2"));
            assertThat(fake.tabHeader).isEqualTo(json(text("h")));
            assertThat(fake.tabFooter).isEqualTo(json(text("f2")));
        } finally {
            org.bukkit.event.HandlerList.unregisterAll(marker);
        }
    }

    @Test
    void aNullActionBarIsEmptyNotTheWordNull() {
        Joined j = join();
        j.player.sendActionBar((Component) null);
        assertThat(j.fake.presentation).containsExactly("bar " + json(Component.empty()));
    }

    @Test
    void actionBarTakesAllItsForms() {
        Joined j = join();
        Component hex = text("hex").color(TextColor.color(0x12, 0x34, 0x56));
        j.player.sendActionBar(hex);
        j.player.sendActionBar((net.kyori.adventure.text.ComponentLike) hex);
        j.player.sendActionBar("plain");
        j.player.sendActionBar('&', "&aplain");
        j.player.sendActionBar((String) null);
        j.player.sendActionBar("");
        j.player.sendActionBar(bungee("b"));
        assertThat(j.fake.presentation)
                .containsExactly(
                        "bar " + json(hex),
                        "bar " + json(hex),
                        "bar " + json(text("plain")),
                        "bar "
                                + json(
                                        text("plain")
                                                .color(
                                                        net.kyori.adventure.text.format
                                                                .NamedTextColor.GREEN)),
                        "bar " + bungeeJson("b"));
    }

    @Test
    void titlesAreSentTimesThenSubtitleThenTitle() {
        Joined j = join();
        j.player.showTitle(
                net.kyori.adventure.title.Title.title(
                        text("t"),
                        text("s"),
                        net.kyori.adventure.title.Title.Times.times(
                                Duration.ofMillis(100),
                                Duration.ofSeconds(1),
                                Duration.ofMillis(49))));
        assertThat(j.fake.presentation)
                .containsExactly(
                        "times 2,20,0", "subtitle " + json(text("s")), "title " + json(text("t")));

        j.fake.presentation.clear();
        j.player.showTitle(net.kyori.adventure.title.Title.title(text("t"), text("s"), null));
        assertThat(j.fake.presentation)
                .containsExactly("subtitle " + json(text("s")), "title " + json(text("t")));

        j.fake.presentation.clear();
        j.player.sendTitlePart(TitlePart.TITLE, text("t"));
        j.player.sendTitlePart(TitlePart.SUBTITLE, text("s"));
        j.player.sendTitlePart(
                TitlePart.TIMES,
                net.kyori.adventure.title.Title.Times.times(
                        Duration.ofSeconds(1), Duration.ofSeconds(2), Duration.ofSeconds(3)));
        assertThat(j.fake.presentation)
                .containsExactly(
                        "title " + json(text("t")),
                        "subtitle " + json(text("s")),
                        "times 20,40,60");
        assertThatThrownBy(() -> j.player.sendTitlePart(TitlePart.TITLE, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value");
        assertThatThrownBy(() -> j.player.sendTitlePart(null, text("x"))).hasMessage("part");
        TitlePart<Component> unknown = new TitlePart<>() {};
        assertThatThrownBy(() -> j.player.sendTitlePart(unknown, text("x")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Unknown TitlePart");

        j.fake.titles.clear();
        j.player.clearTitle();
        j.player.resetTitle();
        assertThat(j.fake.titles).containsExactly("hide", "reset");
    }

    @Test
    void bungeeTitleForms() {
        Joined j = join();
        j.player.setTitleTimes(1, 2, 3);
        j.player.setSubtitle(bungee("s"));
        j.player.setSubtitle(new BaseComponent[] {bungee("s")});
        j.player.showTitle(bungee("t"));
        j.player.showTitle(new BaseComponent[] {bungee("t")});
        assertThat(j.fake.presentation)
                .containsExactly(
                        "times 1,2,3",
                        "subtitle " + bungeeJson("s"),
                        "subtitle " + bungeeJson("s"),
                        "title " + bungeeJson("t"),
                        "title " + bungeeJson("t"));

        List<String> whole =
                List.of("times 1,2,3", "subtitle " + bungeeJson("s"), "title " + bungeeJson("t"));
        j.fake.presentation.clear();
        j.player.showTitle(bungee("t"), bungee("s"), 1, 2, 3);
        assertThat(j.fake.presentation).containsExactlyElementsOf(whole);
        j.fake.presentation.clear();
        j.player.showTitle(
                new BaseComponent[] {bungee("t")}, new BaseComponent[] {bungee("s")}, 1, 2, 3);
        assertThat(j.fake.presentation).containsExactlyElementsOf(whole);

        Title full = new Title(bungee("t"), bungee("s"), 1, 2, 3);
        Title bare = new Title(bungee("t"), (BaseComponent) null, 1, 2, 3);
        j.fake.presentation.clear();
        j.player.sendTitle(full);
        j.player.updateTitle(full);
        assertThat(j.fake.presentation).hasSize(6).startsWith(whole.toArray(String[]::new));
        j.fake.presentation.clear();
        j.player.sendTitle(bare);
        assertThat(j.fake.presentation)
                .containsExactly(
                        "times 1,2,3", "subtitle {\"text\":\"\"}", "title " + bungeeJson("t"));
        j.fake.presentation.clear();
        j.player.updateTitle(bare);
        assertThat(j.fake.presentation).containsExactly("times 1,2,3", "title " + bungeeJson("t"));
    }

    @Test
    void oneTabStateServesEveryForm() throws Exception {
        Joined j = join();
        assertThat(j.player.playerListHeader()).isNull();
        j.player.sendPlayerListHeaderAndFooter(text("h"), text("f"));
        j.player.sendPlayerListHeader(text("h2"));
        assertThat(j.fake.tabHeader).isEqualTo(json(text("h2")));
        assertThat(j.fake.tabFooter).as("the footer stays").isEqualTo(json(text("f")));
        j.player.sendPlayerListFooter((net.kyori.adventure.text.ComponentLike) text("f2"));
        assertThat(j.fake.tabHeader).isEqualTo(json(text("h2")));
        assertThat(j.player.getPlayerListFooter()).isEqualTo("f2");

        // A hex colour in legacy text survives the setter and the getter.
        String hex = "\u00a7x\u00a71\u00a72\u00a73\u00a74\u00a75\u00a76hex";
        j.player.setPlayerListHeader(hex);
        assertThat(j.player.getPlayerListHeader()).isEqualTo(hex);
        assertThat(j.fake.tabHeader).containsIgnoringCase("#123456");
        j.player.setPlayerListHeaderFooter(bungee("bh"), null);
        assertThat(j.player.getPlayerListHeader()).isEqualTo("bh");
        assertThat(j.fake.tabFooter).isNull();
        j.player.setPlayerListHeaderFooter(new BaseComponent[0], new BaseComponent[] {bungee("x")});
        assertThat(j.player.playerListFooter()).isEqualTo(text("x"));
        j.player.setPlayerListHeaderFooter((String) null, null);
        assertThat(j.fake.tabHeader).isNull();

        j.fake.tabHeader = "untouched";
        offThread(() -> j.player.setPlayerListHeader("first"));
        offThread(() -> j.player.setPlayerListHeader("second"));
        assertThat(j.fake.tabHeader).isEqualTo("untouched");
        bridge.tick(1);
        assertThat(j.fake.tabHeader).isEqualTo(json(text("second")));
    }

    @Test
    void everyAdventureSoundSourceAndEmitter() {
        Joined j = join();
        List<String> names = new ArrayList<>();
        for (Sound.Source source : Sound.Source.values()) {
            j.player.playSound(Sound.sound(Key.key(KEY), source, 1f, 1f), Sound.Emitter.self());
            names.add(
                    switch (source) {
                        case RECORD -> "RECORDS";
                        case BLOCK -> "BLOCKS";
                        case PLAYER -> "PLAYERS";
                        default -> source.name();
                    });
        }
        assertThat(j.fake.sounds)
                .containsExactlyElementsOf(
                        names.stream().map(n -> KEY + "|" + n + "|1.0|1.0").toList());
        assertThat(j.fake.emitters).containsOnly(j.fake);
        names.forEach(SoundCategory::valueOf);

        j.fake.places.clear();
        j.fake.seeds.clear();
        Sound seeded = Sound.sound().type(Key.key(KEY)).seed(5L).build();
        j.player.playSound(seeded);
        j.player.playSound(seeded, 1, 2, 3);
        assertThat(j.fake.seeds).containsExactly(5L, 5L);
        assertThat(j.fake.places.get(0)).isEqualTo(j.fake.location());
        assertThat(j.fake.places.get(1).x()).isEqualTo(1);
        assertThat(j.fake.places.get(1).z()).isEqualTo(3);

        Joined other = join();
        j.fake.emitters.clear();
        j.player.playSound(seeded, other.player);
        assertThat(j.fake.emitters).containsExactly(other.fake);
        Sound.Emitter stranger = new Sound.Emitter() {};
        assertThatThrownBy(() -> j.player.playSound(seeded, stranger))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Sound emitter must be an Entity or self(), but was: " + stranger);

        j.fake.sounds.clear();
        j.player.stopSound(Sound.sound(Key.key(KEY), Sound.Source.BLOCK, 1f, 1f));
        j.player.stopSound(SoundStop.source(Sound.Source.PLAYER));
        j.player.stopSound(SoundStop.all());
        assertThat(j.fake.sounds)
                .containsExactly("stop " + KEY + "|BLOCKS", "stop null|PLAYERS", "stop null|null");
    }

    @Test
    void bukkitSoundForms() {
        Joined j = join();
        Location at = j.player.getLocation();
        org.bukkit.Sound sound = org.bukkit.Sound.ENTITY_PLAYER_LEVELUP;
        SoundCategory music = SoundCategory.MUSIC;
        j.player.playSound(at, sound, music, 1f, 1f, 9L);
        j.player.playSound(at, "a.b", music, 1f, 1f, 10L);
        j.player.playSound(j.player, sound, 1f, 1f);
        j.player.playSound(j.player, "a.b", 1f, 1f);
        j.player.playSound(j.player, sound, music, 1f, 1f);
        j.player.playSound(j.player, "a.b", music, 1f, 1f);
        j.player.playSound(j.player, sound, music, 1f, 1f, 11L);
        j.player.playSound(j.player, "a.b", music, 1f, 1f, 12L);
        assertThat(j.fake.sounds)
                .containsExactly(
                        KEY + "|MUSIC|1.0|1.0",
                        "a.b|MUSIC|1.0|1.0",
                        KEY + "|MASTER|1.0|1.0",
                        "a.b|MASTER|1.0|1.0",
                        KEY + "|MUSIC|1.0|1.0",
                        "a.b|MUSIC|1.0|1.0",
                        KEY + "|MUSIC|1.0|1.0",
                        "a.b|MUSIC|1.0|1.0");
        assertThat(j.fake.seeds).startsWith(9L, 10L).endsWith(11L, 12L);
        assertThat(j.fake.emitters).hasSize(6).containsOnly(j.fake);

        j.fake.sounds.clear();
        j.player.playSound((Location) null, sound, 1f, 1f);
        j.player.playSound(at, (org.bukkit.Sound) null, 1f, 1f);
        j.player.playSound(at, sound, null, 1f, 1f);
        j.player.playSound((org.bukkit.entity.Entity) null, sound, 1f, 1f);
        j.player.playSound(j.player, sound, null, 1f, 1f);
        j.player.stopSound((String) null);
        j.player.stopSound((org.bukkit.Sound) null);
        j.player.stopSound((SoundCategory) null);
        assertThat(j.fake.sounds).isEmpty();

        j.player.stopSound(sound);
        j.player.stopSound(sound, music);
        j.player.stopSound(music);
        j.player.stopAllSounds();
        assertThat(j.fake.sounds)
                .containsExactly(
                        "stop " + KEY + "|null",
                        "stop " + KEY + "|MUSIC",
                        "stop null|MUSIC",
                        "stop null|null");
    }

    @Test
    void worldSoundForms() throws Exception {
        Joined j = join();
        org.bukkit.World world = j.player.getWorld();
        FakeWorlds.FakeWorld fake = bridge.worlds.world(j.fake.location().worldKey());
        Location at = new Location(null, 1, 2, 3);
        org.bukkit.Sound sound = org.bukkit.Sound.ENTITY_PLAYER_LEVELUP;
        SoundCategory music = SoundCategory.MUSIC;
        fake.sounds.clear();
        world.playSound(at, sound, music, 1f, 1f, 9L);
        world.playSound(at, "a.b", music, 1f, 1f, 10L);
        world.playSound(j.player, sound, music, 1f, 1f, 11L);
        world.playSound(j.player, "a.b", music, 1f, 1f, 12L);
        String here = j.fake.location().worldKey() + " 1.0,2.0,3.0 ";
        assertThat(fake.sounds)
                .containsExactly(
                        here + KEY + "|MUSIC|1.0|1.0|9",
                        here + "a.b|MUSIC|1.0|1.0|10",
                        j.fake.uuid() + " " + KEY + "|MUSIC|1.0|1.0|11",
                        j.fake.uuid() + " a.b|MUSIC|1.0|1.0|12");

        fake.sounds.clear();
        world.playSound(at, sound, 1f, 1f);
        world.playSound(at, "a.b", 1f, 1f);
        world.playSound(at, sound, music, 1f, 1f);
        world.playSound(at, "a.b", music, 1f, 1f);
        world.playSound(j.player, sound, 1f, 1f);
        world.playSound(j.player, "a.b", 1f, 1f);
        world.playSound(j.player, sound, music, 1f, 1f);
        world.playSound(j.player, "a.b", music, 1f, 1f);
        assertThat(fake.sounds).hasSize(8);

        fake.sounds.clear();
        world.playSound((Location) null, sound, 1f, 1f);
        world.playSound(at, sound, null, 1f, 1f);
        world.playSound((org.bukkit.entity.Entity) null, sound, 1f, 1f);
        world.playSound(j.player, (String) null, 1f, 1f);
        assertThat(fake.sounds).isEmpty();

        List<Throwable> failures = new ArrayList<>();
        Thread thread = new Thread(() -> world.playSound(at, sound, 1f, 1f));
        thread.setUncaughtExceptionHandler((t, e) -> failures.add(e));
        thread.start();
        thread.join();
        assertThat(failures)
                .singleElement()
                .satisfies(e -> assertThat(e).hasMessage("Asynchronous play sound!"));
    }

    @Test
    void offThreadCallsAreQueuedAndBadOnesAreRefusedAtOnce() throws Exception {
        Joined j = join();
        offThread(() -> j.player.sendActionBar(text("later")));
        offThread(() ->
                assertThatThrownBy(() ->
                                j.player.playSound(
                                        Sound.sound(Key.key(KEY), Sound.Source.MASTER, 1f, 1f),
                                        new Sound.Emitter() {}))
                        .isInstanceOf(IllegalArgumentException.class));
        offThread(() ->
                assertThatThrownBy(() -> j.player.sendTitlePart(TitlePart.TITLE, null))
                        .isInstanceOf(NullPointerException.class));
        assertThat(j.fake.presentation).isEmpty();
        bridge.tick(1);
        assertThat(j.fake.presentation).containsExactly("bar " + json(text("later")));
        assertThat(j.fake.sounds).isEmpty();
    }

    @Test
    void spigotMessagesGoToTheActionBarOrTheChat() {
        Joined j = join();
        Player.Spigot spigot = j.player.spigot();
        java.util.UUID sender = java.util.UUID.randomUUID();
        BaseComponent one = bungee("m");
        j.fake.messages.clear();
        spigot.sendMessage(ChatMessageType.ACTION_BAR, one);
        spigot.sendMessage(ChatMessageType.ACTION_BAR, new BaseComponent[] {one});
        spigot.sendMessage(ChatMessageType.ACTION_BAR, sender, one);
        spigot.sendMessage(ChatMessageType.ACTION_BAR, sender, new BaseComponent[] {one});
        assertThat(j.fake.presentation).hasSize(4).containsOnly("bar " + bungeeJson("m"));
        assertThat(j.fake.messages).isEmpty();
        spigot.sendMessage(one);
        spigot.sendMessage(new BaseComponent[] {one});
        spigot.sendMessage(sender, one);
        spigot.sendMessage(sender, new BaseComponent[] {one});
        spigot.sendMessage(ChatMessageType.CHAT, one);
        spigot.sendMessage(ChatMessageType.SYSTEM, new BaseComponent[] {one});
        spigot.sendMessage((ChatMessageType) null, one);
        assertThat(j.fake.messages).hasSize(7).containsOnly("json:" + bungeeJson("m"));
        assertThat(j.fake.presentation).hasSize(4);
    }

    @Test
    void theServerAudienceIsTheConsoleAndThePlayersOfThatMoment() {
        Joined first = join();
        Audience server = Bukkit.getServer();
        first.fake.messages.clear();
        bridge.console.messages.clear();
        server.sendMessage(text("all"));
        assertThat(first.fake.messages).containsExactly("json:" + json(text("all")));
        assertThat(bridge.console.messages).containsExactly("json:" + json(text("all")));

        Joined later = join();
        later.fake.messages.clear();
        server.sendActionBar(text("bar"));
        server.sendMessage(text("again"));
        assertThat(later.fake.messages).containsExactly("json:" + json(text("again")));
        assertThat(later.fake.presentation).containsExactly("bar " + json(text("bar")));
        assertThat(Bukkit.getServer().audiences())
                .map(Object.class::cast)
                .contains(Bukkit.getConsoleSender(), first.player, later.player);
    }
}
