// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import com.destroystokyo.paper.profile.ProfileProperty;
import dev.brms.eris.bridge.CommandHandler;
import dev.brms.eris.bridge.CommandOwner;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import org.bukkit.Bukkit;
import org.bukkit.command.Command;
import org.bukkit.command.CommandSender;
import org.bukkit.command.PluginIdentifiableCommand;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The commands a plugin puts in the command map at run time (Cloud, ACF; SkinsRestorer's {@code
 * /skin}) and the SkinsRestorer-driven player calls: {@code ErisCommandMap}, {@code
 * hidePlayer}/{@code canSee} with a player that is not an {@code ErisPlayer} (the facade's {@code
 * CraftPlayer}) and {@code setPlayerProfile} (ADR-035).
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RuntimeCommandsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;
    private ErisServer server;
    private Plugin hello;
    private final List<String> errors = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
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
        server = (ErisServer) Bukkit.getServer();
        hello = Bukkit.getPluginManager().getPlugin("Hello");
        server.getLogger()
                .addHandler(
                        new Handler() {
                            @Override
                            public void publish(LogRecord record) {
                                if (record.getLevel() == Level.SEVERE) {
                                    errors.add(record.getMessage());
                                } else if (record.getLevel() == Level.WARNING) {
                                    warnings.add(record.getMessage());
                                }
                            }

                            @Override
                            public void flush() {}

                            @Override
                            public void close() {}
                        });
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    /** A framework command: no plugin in its signature. */
    private static class Plain extends Command {
        final List<String> ran = new ArrayList<>();

        Plain(String name) {
            super(name);
        }

        @Override
        public boolean execute(CommandSender sender, String label, String[] args) {
            ran.add(label);
            return true;
        }
    }

    private class Owned extends Plain implements PluginIdentifiableCommand {
        Owned(String name) {
            super(name);
        }

        @Override
        public Plugin getPlugin() {
            return hello;
        }
    }

    // ---- ErisCommandMap -------------------------------------------------------------------

    @Test
    void aRuntimeCommandIsRootedAtItsLabelWithTheNamespacedAliasAndRuns() {
        Plain command = new Plain("orig");
        command.setAliases(List.of("sk"));

        Bukkit.getCommandMap().register("other", "sr", command);

        assertThat(bridge.commands).containsKeys("other", "sr:other", "sk");
        assertThat(bridge.commands).doesNotContainKey("orig");
        bridge.commands.get("other").execute(bridge.console(), "other", new String[0]);
        assertThat(command.ran).containsExactly("other");
        assertThat(bridge.commands().ownerOf("other")).isEqualTo(CommandOwner.PLUGIN);
        assertThat(bridge.commands().ownerOf("nothing")).isEqualTo(CommandOwner.NONE);
    }

    @Test
    void aSecondRegistrationWithMoreAliasesReRegistersTheCommand() {
        Plain command = new Plain("again");
        command.setAliases(List.of("a1"));
        Bukkit.getCommandMap().register("again", "sr", command);
        assertThat(bridge.commands).containsKey("a1").doesNotContainKey("a2");

        // Bukkit ignores setAliases while the command is registered: it takes them again only
        // after the command left the map.
        command.unregister(Bukkit.getCommandMap());
        Bukkit.getCommandMap().getKnownCommands().values().removeIf(known -> known == command);
        command.setAliases(List.of("a1", "a2"));
        Bukkit.getCommandMap().register("again", "sr", command);

        assertThat(bridge.commands).containsKeys("again", "a1", "a2");
    }

    @Test
    void aNameTheGameOwnsIsNotReplacedButTheNamespacedNameIsStillTheirs() {
        CommandHandler mod = (sender, label, args) -> true;
        bridge.commands.put("taken", mod);

        Bukkit.getCommandMap().register("taken", "sr", new Plain("taken"));

        assertThat(bridge.commands.get("taken")).isSameAs(mod);
        assertThat(bridge.commands).containsKey("sr:taken");
    }

    @Test
    void disablingThePluginRemovesItsRuntimeCommandsFromTheDispatcherAndTheMap() {
        Owned owned = new Owned("gone");
        Plain stays = new Plain("stays");
        Bukkit.getCommandMap().register("gone", "hello", owned);
        Bukkit.getCommandMap().register("stays", "other", stays);
        assertThat(bridge.commands).containsKeys("gone", "hello:gone");

        server.simpleCommandMap().unregisterOf(hello);

        assertThat(bridge.commands).doesNotContainKeys("gone", "hello:gone").containsKey("stays");
        assertThat(server.simpleCommandMap().getKnownCommands())
                .doesNotContainKeys("gone", "hello:gone")
                .containsKey("stays");
    }

    @Test
    void aFrameworkCommandIsOwnedByTheLoaderOfItsClass() {
        Plain framework = new Plain("framework");
        Bukkit.getCommandMap().register("framework", "sr", framework);
        java.util.function.Function<Command, Plugin> byLoader =
                command -> ErisCommandMap.ownerOf(command, loader -> hello);
        assertThat(ErisCommandMap.ownerOf(framework)).isNull();
        assertThat(ErisCommandMap.ownerOf(new Owned("x"))).isSameAs(hello);
        assertThat(byLoader.apply(framework)).isSameAs(hello);

        server.simpleCommandMap().unregisterOf(hello, byLoader);

        assertThat(bridge.commands).doesNotContainKeys("framework", "sr:framework");
        assertThat(server.simpleCommandMap().getKnownCommands())
                .doesNotContainKeys("framework", "sr:framework");
    }

    @Test
    void aCommandThatThrowsIsIsolatedWhetherOrNotAPluginOwnsIt() {
        Command boom =
                new Owned("boom") {
                    @Override
                    public boolean execute(CommandSender sender, String label, String[] args) {
                        throw new IllegalStateException("plugin bug");
                    }
                };
        Command anonymous =
                new Plain("boomless") {
                    @Override
                    public boolean execute(CommandSender sender, String label, String[] args) {
                        throw new IllegalStateException("framework bug");
                    }
                };
        Bukkit.getCommandMap().register("boom", "hello", boom);
        Bukkit.getCommandMap().register("boomless", "sr", anonymous);
        int before = errors.size();

        assertThat(bridge.commands.get("boom").execute(bridge.console(), "boom", new String[0]))
                .isTrue();
        assertThat(
                        bridge.commands
                                .get("boomless")
                                .execute(bridge.console(), "boomless", new String[0]))
                .isTrue();

        assertThat(errors.size()).isGreaterThanOrEqualTo(before + 1);
        assertThat(errors).anyMatch(message -> message.contains("boomless"));
    }

    // ---- Player calls ---------------------------------------------------------------------

    /** A player that is not an ErisPlayer (the facade's CraftPlayer) and is known by UUID only. */
    private static Player facadePlayer(UUID id) {
        return (Player)
                java.lang.reflect.Proxy.newProxyInstance(
                        RuntimeCommandsTest.class.getClassLoader(),
                        new Class<?>[] {Player.class},
                        (proxy, method, args) ->
                                switch (method.getName()) {
                                    case "getUniqueId" -> id;
                                    case "hashCode" -> id.hashCode();
                                    case "equals" -> proxy == args[0];
                                    default ->
                                            throw new UnsupportedOperationException(
                                                    method.getName());
                                });
    }

    @Test
    void hidePlayerShowPlayerAndCanSeeAcceptAPlayerThatIsNotAnErisPlayer() {
        FakeBridge.FakePlayer viewerBridge = bridge.connect("Viewer");
        FakeBridge.FakePlayer targetBridge = bridge.connect("Target");
        Player viewer = Bukkit.getPlayer(viewerBridge.uuid());
        Player target = facadePlayer(targetBridge.uuid());

        assertThat(viewer.canSee(target)).isTrue();
        viewer.hidePlayer(hello, target);
        assertThat(viewerBridge.canSee(targetBridge)).isFalse();
        assertThat(viewer.canSee(target)).isFalse();
        viewer.showPlayer(hello, target);
        assertThat(viewer.canSee(target)).isTrue();

        // A player never hides from itself, whatever object stands for it.
        viewer.hidePlayer(hello, facadePlayer(viewerBridge.uuid()));
        assertThat(viewer.canSee(viewer)).isTrue();
    }

    @Test
    void aCommandBlockSenderReportsItsBlock() {
        var origin =
                new dev.brms.eris.bridge.LocationRecord(
                        "minecraft:overworld", 3.5, 64.0, -2.5, 0f, 0f);
        var sender =
                new FakeBridge.FakeSender("@") {
                    @Override
                    public dev.brms.eris.bridge.SenderKind kind() {
                        return dev.brms.eris.bridge.SenderKind.COMMAND_BLOCK;
                    }

                    @Override
                    public dev.brms.eris.bridge.LocationRecord blockOrigin() {
                        return origin;
                    }
                };

        var wrapped = (org.bukkit.command.BlockCommandSender) server.objects().sender(sender);
        var block = wrapped.getBlock();

        assertThat(block.getX()).isEqualTo(3);
        assertThat(block.getY()).isEqualTo(64);
        assertThat(block.getZ()).isEqualTo(-3);
        assertThat(wrapped.getName()).isEqualTo("@");
    }

    @Test
    void aQueuedProfileWriteStillNamesTheCallingPlugin() throws Exception {
        FakeBridge.FakePlayer fake = bridge.connect("Queued");
        Player player = Bukkit.getPlayer(fake.uuid());
        com.destroystokyo.paper.profile.PlayerProfile profile =
                Bukkit.createProfile(fake.uuid(), "Queued");
        profile.setProperty(new ProfileProperty("textures", "value"));
        var previous = CallerPlugin.source;
        try {
            CallerPlugin.source = () -> "SkinPlugin";
            Thread worker = new Thread(() -> player.setPlayerProfile(profile));
            worker.start();
            worker.join();
        } finally {
            CallerPlugin.source = previous;
        }
        assertThat(fake.profileOrigins).isEmpty(); // queued, not yet run

        server.mainQueue().drain();

        assertThat(fake.profileOrigins).containsExactly("SkinPlugin");
    }

    @Test
    void setPlayerProfileCopiesThePropertiesOnceAndWarnsWhenTheIdentityDiffers() {
        FakeBridge.FakePlayer fake = bridge.connect("Skinned");
        Player player = Bukkit.getPlayer(fake.uuid());
        com.destroystokyo.paper.profile.PlayerProfile profile =
                Bukkit.createProfile(fake.uuid(), "Skinned");
        profile.setProperty(new ProfileProperty("textures", "value", "signature"));

        player.setPlayerProfile(profile);

        assertThat(fake.profileWrites).hasSize(1);
        assertThat(fake.profileWrites.get(0))
                .containsExactly(
                        new dev.brms.eris.bridge.ProfileProperty(
                                "textures", "value", java.util.Optional.of("signature")));
        assertThat(warnings).noneMatch(message -> message.contains("Changing the name"));

        com.destroystokyo.paper.profile.PlayerProfile other =
                Bukkit.createProfile(UUID.randomUUID(), "Someone");
        other.setProperty(new ProfileProperty("textures", "v2"));
        player.setPlayerProfile(other);
        player.setPlayerProfile(other);

        assertThat(fake.profileWrites).hasSize(3);
        assertThat(fake.profileWrites.get(2))
                .containsExactly(
                        new dev.brms.eris.bridge.ProfileProperty(
                                "textures", "v2", java.util.Optional.empty()));
        assertThat(warnings.stream().filter(m -> m.contains("Changing the name")).count())
                .isEqualTo(1);
    }

    @Test
    void setPlayerProfileOffTheServerThreadIsQueuedToTheNextTick() throws Exception {
        FakeBridge.FakePlayer fake = bridge.connect("Async");
        Player player = Bukkit.getPlayer(fake.uuid());
        com.destroystokyo.paper.profile.PlayerProfile profile =
                Bukkit.createProfile(fake.uuid(), "Async");
        profile.setProperty(new ProfileProperty("textures", "v"));

        Thread thread = new Thread(() -> player.setPlayerProfile(profile));
        thread.start();
        thread.join();

        assertThat(fake.profileWrites).isEmpty();
        bridge.tick(1);
        assertThat(fake.profileWrites).hasSize(1);
    }
}
