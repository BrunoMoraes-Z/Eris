// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.plugin.LoadedPlugin;
import dev.brms.eris.plugin.PluginState;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import org.bukkit.Bukkit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

/**
 * Loads the built fixture jars from a temporary {@code plugins/} directory and exercises them
 * through a fake bridge: no Minecraft, no NeoForge. One JVM per test class (Bukkit's server is a
 * singleton), and the tests run in order because they share the running server.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class PaperBindingEndToEndTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws IOException {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        for (String fixture : List.of("hello", "failing", "flaky", "papermain", "papersolo")) {
            Files.copy(
                    fixtureJar(fixture),
                    plugins.resolve(fixture + ".jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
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
        if (binding != null) {
            binding.close();
        }
    }

    static Path fixtureJar(String name) {
        for (String entry :
                System.getProperty("eris.fixtureJars").split(java.io.File.pathSeparator)) {
            Path path = Path.of(entry);
            if (path.getFileName().toString().startsWith("eris-fixture-" + name + "-")) {
                return path;
            }
        }
        throw new IllegalStateException("fixture jar not found: " + name);
    }

    private LoadedPlugin plugin(String name) {
        return binding.runtime().plugin(name).orElseThrow();
    }

    @Test
    @Order(1)
    void bukkitServerIsPublishedWithEris() {
        assertThat(Bukkit.getServer()).isNotNull();
        assertThat(Bukkit.getName()).isEqualTo("Eris");
        assertThat(Bukkit.getBukkitVersion()).isEqualTo("1.21.1-R0.1-SNAPSHOT");
    }

    @Test
    @Order(1)
    void versionStringsHavePapersShape() {
        // Paper: ServerBuildInfo VERSION_SIMPLE + " (MC: " + minecraft version + ")".
        assertThat(Bukkit.getVersion()).matches("1\\.21\\.1-DEV-eris[^\\s-]+ \\(MC: 1\\.21\\.1\\)");
        assertThat(Bukkit.getMinecraftVersion()).isEqualTo("1.21.1");
        // The regex PaperLib uses to read the Minecraft version from Server#getVersion.
        var paperLib =
                java.util.regex.Pattern.compile("\\(MC: (\\d)\\.(\\d+)\\.?(\\d+)?\\)")
                        .matcher(Bukkit.getVersion());
        assertThat(paperLib.find()).isTrue();
        assertThat(paperLib.group(2)).isEqualTo("21");
        assertThat(paperLib.group(3)).isEqualTo("1");
        // What EssentialsX-style checks parse out of getBukkitVersion.
        assertThat(Bukkit.getBukkitVersion())
                .matches("\\d+\\.\\d+(\\.\\d+)?-R\\d+\\.\\d+(-SNAPSHOT)?");
    }

    /** What the pinned Paper 1.21.1 build 133 prints (manifest Implementation-Version + MC). */
    private static final String PAPER_133_VERSION = "1.21.1-133-3cb8529 (MC: 1.21.1)";

    @Test
    @Order(1)
    void versionRegexesThatPluginsUseReadTheSameValuesFromPaperAndEris() {
        // PaperLib, EssentialsX style and ProtocolLib style extraction of the Minecraft version.
        List<java.util.regex.Pattern> patterns =
                List.of(
                        java.util.regex.Pattern.compile("\\(MC: (\\d)\\.(\\d+)\\.?(\\d+)?\\)"),
                        java.util.regex.Pattern.compile("\\(MC: (\\d+\\.\\d+(?:\\.\\d+)?)\\)"),
                        java.util.regex.Pattern.compile(".*\\(MC: (\\d\\.\\d+(\\.\\d+)?)\\)"));

        for (java.util.regex.Pattern pattern : patterns) {
            var paper = pattern.matcher(PAPER_133_VERSION);
            var eris = pattern.matcher(Bukkit.getVersion());
            assertThat(paper.find()).as("Paper matches " + pattern).isTrue();
            assertThat(eris.find()).as("Eris matches " + pattern).isTrue();
            assertThat(eris.group(1)).isEqualTo(paper.group(1));
        }
        // The overall shape: "<version-and-build> (MC: <minecraft>)", one space before the bracket.
        assertThat(Bukkit.getVersion()).matches("\\S+ \\(MC: \\d+\\.\\d+(\\.\\d+)?\\)");
        assertThat(PAPER_133_VERSION).matches("\\S+ \\(MC: \\d+\\.\\d+(\\.\\d+)?\\)");
        // The Bukkit version that ViaVersion and EssentialsX parse is the API version.
        assertThat(Bukkit.getBukkitVersion()).isEqualTo("1.21.1-R0.1-SNAPSHOT");
    }

    @Test
    @Order(1)
    void packageSniffersDoNotCrashAndTheServerClassIsNotPublicApi() {
        Class<?> serverClass = Bukkit.getServer().getClass();

        // A sniffer doing getPackage().getName().split("\\.")[3] must not throw.
        String[] segments = serverClass.getPackage().getName().split("\\.");
        assertThat(segments).hasSizeGreaterThan(3);
        assertThat(segments[3]).isEqualTo("mc1211");
        // G1, amended by ADR-012: the class is public only so the CraftBukkit facade can extend
        // it, but plugins cannot construct it and reach the server through org.bukkit.Server.
        for (var constructor : serverClass.getDeclaredConstructors()) {
            assertThat(java.lang.reflect.Modifier.isPublic(constructor.getModifiers()))
                    .as("constructor %s", constructor)
                    .isFalse();
        }
    }

    @Test
    @Order(2)
    void pluginsLoadInDependencyOrderAndEnableAfterAllLoaded() {
        List<String> log = bridge.console.messages;

        assertThat(log.indexOf("papermain: onLoad")).isGreaterThanOrEqualTo(0);
        assertThat(log.indexOf("papermain: onLoad")).isLessThan(log.indexOf("hello: enabled"));
        assertThat(log.indexOf("hello: enabled"))
                .isLessThan(log.indexOf("papermain: onEnable sees Hello=true"));
        assertThat(plugin("Hello").state()).isEqualTo(PluginState.ENABLED);
        assertThat(plugin("PaperMain").state()).isEqualTo(PluginState.ENABLED);
    }

    @Test
    @Order(3)
    void pluginsSeeAnyLoadedPluginLikePapersGlobalClassGroup() {
        // Paper's legacy loader falls back to the classes of every loaded plugin (ADR-007
        // amendment); Vault finds an optional economy plugin that way.
        assertThat(bridge.console.messages).contains("flaky: sees Hello=true");
        assertThat(bridge.console.messages).contains("papermain: onEnable sees Hello=true");
        // A legacy plugin also sees a paper-plugin.yml plugin's classes (Paper: the Spigot group
        // falls back to every loaded plugin) ...
        assertThat(bridge.console.messages).contains("flaky: sees PaperSolo=true");
        // ... but a paper plugin with no declared dependency sees no other plugin.
        assertThat(bridge.console.messages).contains("papersolo: sees Hello=false");
    }

    @Test
    @Order(4)
    void aPluginThatThrowsInOnEnableIsDisabledWithoutAffectingTheOthers() {
        assertThat(plugin("Failing").state()).isEqualTo(PluginState.FAILED);
        assertThat(plugin("Failing").failure()).contains("onEnable");
        assertThat(bridge.console.messages).contains("failing: enabling", "failing: disabled");
        assertThat(plugin("Hello").state()).isEqualTo(PluginState.ENABLED);
        assertThat(plugin("Flaky").state()).isEqualTo(PluginState.ENABLED);
    }

    @Test
    @Order(5)
    void helloCommandRepliesToTheSender() {
        FakeBridge.FakePlayer alex = new FakeBridge.FakePlayer("Alex");

        assertThat(bridge.commands).containsKey("hello");
        bridge.dispatch(alex, "hello");

        assertThat(alex.messages).containsExactly("Hello, Alex!");
    }

    @Test
    @Order(3)
    void classLoadersAreParallelCapable() {
        assertThat(((PaperPluginClassLoader) plugin("Hello").classLoader()).parallelCapable())
                .isTrue();
    }

    @Test
    @Order(6)
    void scheduledTaskRunsOnTheNextTick() {
        assertThat(bridge.console.messages).doesNotContain("hello: scheduled task ran");

        bridge.tick(1);

        assertThat(bridge.console.messages).contains("hello: scheduled task ran");
        assertThat(Bukkit.getCurrentTick()).isEqualTo(1);
    }

    @Test
    @Order(7)
    void joinSendsTheWelcomeMessage() {
        FakeBridge.FakePlayer steve = bridge.connect("Steve");

        assertThat(steve.messages).containsExactly("Welcome, Steve!");
    }

    @Test
    @Order(8)
    void aPluginWhoseHandlerKeepsThrowingIsDisabledAndTheOthersKeepWorking() {
        for (int i = 0; i < 12; i++) {
            bridge.connect("Joiner" + i);
        }

        assertThat(plugin("Flaky").state()).isEqualTo(PluginState.DISABLED);
        assertThat(plugin("Flaky").boundary().stats().tripped()).isTrue();
        FakeBridge.FakePlayer last = bridge.connect("After");
        assertThat(last.messages).containsExactly("Welcome, After!");
        assertThat(plugin("Hello").state()).isEqualTo(PluginState.ENABLED);
    }

    @Test
    @Order(9)
    void quitAndChatHooksWithoutListenersAreHarmless() {
        FakeBridge.FakePlayer steve = bridge.online.get(0);

        bridge.chat.fire(new dev.brms.eris.bridge.PlayerChat(steve, "hi"));
        bridge.quit.fire(new dev.brms.eris.bridge.PlayerQuit(steve));

        assertThat(steve.messages).containsExactly("Welcome, Steve!");
    }

    @Test
    @Order(9)
    void theHelpMapAcceptsTopicsAndFactoriesAsWorldEditNeedsAtLoad() {
        org.bukkit.help.HelpMap map = Bukkit.getServer().getHelpMap();
        map.registerHelpTopicFactory(
                org.bukkit.command.defaults.BukkitCommand.class, command -> null);
        org.bukkit.help.HelpTopic topic =
                new org.bukkit.help.GenericCommandHelpTopic(
                        new org.bukkit.command.defaults.BukkitCommand("probe") {
                            @Override
                            public boolean execute(
                                    org.bukkit.command.CommandSender sender,
                                    String label,
                                    String[] args) {
                                return true;
                            }
                        });
        map.addTopic(topic);

        assertThat(map.getHelpTopic("/probe")).isSameAs(topic);
        assertThat(map.getHelpTopics()).contains(topic);
        assertThat(map.getIgnoredPlugins()).isEmpty();
    }

    @Test
    @Order(9)
    void thePluginManagerHoldsTheServersCommandMapInASpigotNamedField() throws Exception {
        Object manager = Bukkit.getPluginManager();
        java.lang.reflect.Field field = manager.getClass().getDeclaredField("commandMap");
        field.setAccessible(true);

        assertThat(field.get(manager)).isSameAs(Bukkit.getServer().getCommandMap());
    }

    @Test
    @Order(9)
    void pluginLookupIsCaseInsensitiveAndHonoursProvides() {
        org.bukkit.plugin.PluginManager manager = Bukkit.getPluginManager();

        assertThat(manager.getPlugin("hello")).isSameAs(manager.getPlugin("Hello")).isNotNull();
        // Paper: lookupNames.putIfAbsent(provided name, plugin), so a plugin that provides
        // WorldEdit answers getPlugin("WorldEdit") and isPluginEnabled("WorldEdit").
        assertThat(manager.getPlugin("HelloProvided")).isSameAs(manager.getPlugin("Hello"));
        assertThat(manager.getPlugin("helloprovided")).isNotNull();
        assertThat(manager.isPluginEnabled("HelloProvided")).isTrue();
        assertThat(manager.getPlugin("NoSuchPlugin")).isNull();
    }

    @Test
    @Order(10)
    void disablingRunsOnDisableAndRemovesCommands() {
        binding.close();

        assertThat(bridge.console.messages).contains("hello: disabled");
        assertThat(bridge.commands).doesNotContainKey("hello");
        assertThat(plugin("Hello").state()).isEqualTo(PluginState.DISABLED);
        binding = null;
    }
}
