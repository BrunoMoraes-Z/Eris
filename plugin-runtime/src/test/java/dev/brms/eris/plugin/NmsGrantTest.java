// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.FacadeLoader;
import dev.brms.eris.plugin.loader.NmsGrants;
import dev.brms.eris.plugin.loader.ParentPolicy;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.IOException;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.JavaCompiler;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The per-plugin NMS grant (ADR-013) and the facade loader (ADR-012) with stand-ins: a "game layer"
 * jar holding {@code net.minecraft.fake.Game} and a "facade" jar holding {@code
 * org.bukkit.craftbukkit.Facade}, which refers to it. Real Minecraft is covered by the NMS
 * GameTests.
 */
class NmsGrantTest {

    private static final String GAME_SOURCE =
            "package net.minecraft.fake; public class Game { public static String hi() { return \"game\"; } }";
    private static final String FACADE_SOURCE =
            "package org.bukkit.craftbukkit; public class Facade {"
                    + " public static Class<?> handleType() { return net.minecraft.fake.Game.class; } }";

    private static final String FACADE_STUB =
            "package org.bukkit.craftbukkit; public class Facade {}";

    /** Compiles {@code source} (and what is already compiled in {@code classpath}) into a jar. */
    private static Path jar(Path dir, String jarName, String className, String source, Path... cp)
            throws IOException {
        Path src = dir.resolve(jarName + "-src");
        Path out = dir.resolve(jarName + "-out");
        Files.createDirectories(
                src.resolve(className.substring(0, className.lastIndexOf('.')).replace('.', '/')));
        Files.createDirectories(out);
        Path file = src.resolve(className.replace('.', '/') + ".java");
        Files.writeString(file, source, StandardCharsets.UTF_8);
        JavaCompiler compiler = ToolProvider.getSystemJavaCompiler();
        StringBuilder classpath = new StringBuilder();
        for (Path p : cp) {
            classpath.append(p).append(java.io.File.pathSeparator);
        }
        int status =
                compiler.run(
                        null,
                        null,
                        null,
                        "-d",
                        out.toString(),
                        "-cp",
                        classpath.toString(),
                        file.toString());
        assertThat(status).isZero();
        Path jar = dir.resolve(jarName + ".jar");
        try (JarOutputStream zip = new JarOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new JarEntry(className.replace('.', '/') + ".class"));
            zip.write(Files.readAllBytes(out.resolve(className.replace('.', '/') + ".class")));
            zip.closeEntry();
        }
        return jar;
    }

    private static Path pluginJar(Path dir) throws IOException {
        return jar(
                dir,
                "plugin",
                "dev.brms.eris.fixture.P",
                "package dev.brms.eris.fixture; public class P {}");
    }

    /**
     * ADR-059: the facade links two NeoForge classes by exact name from the game layer (the
     * snapshots of its {@code setBlockState} shim, the fake players of {@code //regen}); no plugin
     * sees them, with either overlay.
     */
    @ParameterizedTest
    @ValueSource(strings = {"BlockSnapshot", "FakePlayerFactory"})
    void theFacadeSeesItsTwoNeoForgeClassesAndNoPluginDoes(String simpleName, @TempDir Path tmp)
            throws Exception {
        String name = "net.neoforged.neoforge.common.util." + simpleName;
        Path game =
                jar(
                        tmp,
                        "game",
                        name,
                        "package net.neoforged.neoforge.common.util; public class "
                                + simpleName
                                + " {}");
        Path facade = jar(tmp, "facade", "org.bukkit.craftbukkit.Facade", FACADE_STUB);
        try (URLClassLoader gameLayer =
                        new URLClassLoader(
                                new URL[] {game.toUri().toURL()}, getClass().getClassLoader());
                PluginLayerLoader layer =
                        new PluginLayerLoader(
                                List.of(), getClass().getClassLoader(), ParentPolicy.standard());
                FacadeLoader facadeLoader = new FacadeLoader(List.of(facade), layer, gameLayer)) {
            assertThat(facadeLoader.loadClass(name).getClassLoader()).isSameAs(gameLayer);
            assertThat(facadeLoader.overlay().find(name)).isNull();
            assertThat(facadeLoader.facadeOnlyOverlay().find(name)).isNull();
            assertThatThrownBy(() -> layer.loadClass(name))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    @Test
    void grantsParseCommentsBlankLinesAndCase() {
        NmsGrants grants =
                NmsGrants.parse(
                        List.of(
                                "# the admin list",
                                "",
                                "  WorldEdit  # fast adapter",
                                "LuckPerms"));

        assertThat(grants.isEmpty()).isFalse();
        assertThat(grants.granted("worldedit")).isTrue();
        assertThat(grants.granted("LUCKPERMS")).isTrue();
        assertThat(grants.granted("Vault")).isFalse();
        assertThat(NmsGrants.parse(List.of("# nothing", " ")).isEmpty()).isTrue();
    }

    @Test
    void theHintOnlyAppliesToMinecraftAndFacadeNames() {
        assertThat(ParentPolicy.grantHint("net.minecraft.server.MinecraftServer", "P"))
                .contains("plugin P")
                .contains("nms-plugins")
                .contains("eris.toml");
        assertThat(ParentPolicy.grantHint("org.bukkit.craftbukkit.entity.CraftPlayer", "P"))
                .isNotNull();
        assertThat(ParentPolicy.grantHint("com.mojang.authlib.GameProfile", "P")).isNotNull();
        assertThat(ParentPolicy.grantHint("org.bukkit.Bukkit", "P")).isNull();
        assertThat(ParentPolicy.grantHint("com.example.Missing", "P")).isNull();
    }

    @Test
    void anUngrantedPluginGetsAClearMessageAndAGrantedOneSeesTheClasses(@TempDir Path tmp)
            throws Exception {
        Path game = jar(tmp, "game", "net.minecraft.fake.Game", GAME_SOURCE);
        Path facade = jar(tmp, "facade", "org.bukkit.craftbukkit.Facade", FACADE_SOURCE, game);
        Path plugin = pluginJar(tmp);
        AtomicReference<ParentPolicy.Overlay> overlay = new AtomicReference<>();
        ParentPolicy policy =
                ParentPolicy.standard()
                        .withOverlays(name -> name.equals("Granted") ? overlay.get() : null);
        try (URLClassLoader gameLayer =
                        new URLClassLoader(
                                new URL[] {game.toUri().toURL()}, getClass().getClassLoader());
                PluginLayerLoader layer =
                        new PluginLayerLoader(List.of(), getClass().getClassLoader(), policy);
                FacadeLoader facadeLoader = new FacadeLoader(List.of(facade), layer, gameLayer)) {
            overlay.set(facadeLoader.overlay());
            try (PluginClassLoader granted =
                            new PluginClassLoader("Granted", plugin, layer, List.of(), n -> null);
                    PluginClassLoader ungranted =
                            new PluginClassLoader(
                                    "Ungranted", plugin, layer, List.of(), n -> null)) {
                Class<?> facadeClass = granted.loadClass("org.bukkit.craftbukkit.Facade");
                Class<?> gameClass = granted.loadClass("net.minecraft.fake.Game");

                assertThat(facadeClass.getClassLoader()).isSameAs(facadeLoader);
                assertThat(gameClass.getClassLoader()).isSameAs(gameLayer);
                // The facade resolved the Minecraft class through the game layer: one class.
                assertThat(facadeClass.getMethod("handleType").invoke(null)).isSameAs(gameClass);

                assertThatThrownBy(() -> ungranted.loadClass("org.bukkit.craftbukkit.Facade"))
                        .isInstanceOf(ClassNotFoundException.class)
                        .hasMessageContaining("plugin Ungranted has no NMS access")
                        .hasMessageContaining("nms-plugins");
                assertThatThrownBy(() -> ungranted.loadClass("net.minecraft.fake.Game"))
                        .isInstanceOf(ClassNotFoundException.class)
                        .hasMessageContaining("nms-plugins");
                // A name outside the grant keeps the plain message, for both.
                assertThatThrownBy(() -> ungranted.loadClass("com.example.Missing"))
                        .isInstanceOf(ClassNotFoundException.class)
                        .hasMessage("com.example.Missing");
                assertThatThrownBy(() -> granted.loadClass("net.minecraft.fake.Absent"))
                        .isInstanceOf(ClassNotFoundException.class)
                        .hasMessage("net.minecraft.fake.Absent");
            }
            // Neither the layer nor the game layer can see the facade.
            assertThatThrownBy(() -> layer.loadClass("org.bukkit.craftbukkit.Facade"))
                    .isInstanceOf(ClassNotFoundException.class);
            assertThatThrownBy(() -> gameLayer.loadClass("org.bukkit.craftbukkit.Facade"))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    /**
     * ADR-036 item 5: the facade-only tier serves the facade classes and nothing of Minecraft. A
     * plugin that reflects on a facade class with a Minecraft-typed field (LuckPerms and {@code
     * CraftHumanEntity#perm}) reads and writes the field, because the facade links in its own
     * loader; the same plugin asking for a {@code net.minecraft} name still gets the grant hint.
     */
    @Test
    void theFacadeOnlyTierSeesTheFacadeButNotMinecraft(@TempDir Path tmp) throws Exception {
        Path game = jar(tmp, "game", "net.minecraft.fake.Game", GAME_SOURCE);
        String holder =
                "package org.bukkit.craftbukkit.entity; public class Holder {"
                        + " protected volatile net.minecraft.fake.Game perm;"
                        + " public Holder() { perm = new net.minecraft.fake.Game(); } }";
        Path facade = jar(tmp, "facade", "org.bukkit.craftbukkit.entity.Holder", holder, game);
        Path plugin = pluginJar(tmp);
        AtomicReference<ParentPolicy.Overlay> full = new AtomicReference<>();
        AtomicReference<ParentPolicy.Overlay> only = new AtomicReference<>();
        ParentPolicy policy =
                ParentPolicy.standard()
                        .withOverlays(name ->
                                name.equals("Full")
                                        ? full.get()
                                        : name.equals("Only") ? only.get() : null);
        try (URLClassLoader gameLayer =
                        new URLClassLoader(
                                new URL[] {game.toUri().toURL()}, getClass().getClassLoader());
                PluginLayerLoader layer =
                        new PluginLayerLoader(List.of(), getClass().getClassLoader(), policy);
                FacadeLoader facadeLoader = new FacadeLoader(List.of(facade), layer, gameLayer)) {
            full.set(facadeLoader.overlay());
            only.set(facadeLoader.facadeOnlyOverlay());
            try (PluginClassLoader tier =
                    new PluginClassLoader("Only", plugin, layer, List.of(), n -> null)) {
                Class<?> holderClass =
                        Class.forName("org.bukkit.craftbukkit.entity.Holder", true, tier);
                java.lang.reflect.Field perm = holderClass.getDeclaredField("perm");
                perm.setAccessible(true);
                Object instance = holderClass.getConstructor().newInstance();

                assertThat(holderClass.getClassLoader()).isSameAs(facadeLoader);
                assertThat(perm.get(instance).getClass().getName())
                        .isEqualTo("net.minecraft.fake.Game");
                perm.set(instance, null);
                assertThat(perm.get(instance)).isNull();
                // Minecraft itself stays invisible to the tier.
                assertThatThrownBy(() -> tier.loadClass("net.minecraft.fake.Game"))
                        .isInstanceOf(ClassNotFoundException.class);
                assertThatThrownBy(() -> Class.forName("net.minecraft.fake.Game", true, tier))
                        .isInstanceOf(ClassNotFoundException.class);
                // Documenting test (ADR-036 item 5): the tier is a visibility boundary, not a
                // security one. A plugin that holds a facade object reaches the game layer through
                // that object's own class loader.
                assertThat(holderClass.getClassLoader().loadClass("net.minecraft.fake.Game"))
                        .isNotNull();
            }
        }
    }

    /** ADR-059: the watchdog class by exact name, to full grants only. */
    @Test
    void theWatchdogClassIsServedToFullGrantsOnly(@TempDir Path tmp) throws Exception {
        Path facade =
                jar(
                        tmp,
                        "facade",
                        ParentPolicy.WATCHDOG_CLASS,
                        "package org.spigotmc; public class WatchdogThread {}");
        Path plugin = pluginJar(tmp);
        AtomicReference<ParentPolicy.Overlay> full = new AtomicReference<>();
        AtomicReference<ParentPolicy.Overlay> only = new AtomicReference<>();
        ParentPolicy policy =
                ParentPolicy.standard()
                        .withOverlays(name ->
                                name.equals("Full")
                                        ? full.get()
                                        : name.equals("Only") ? only.get() : null);
        try (PluginLayerLoader layer =
                        new PluginLayerLoader(List.of(), getClass().getClassLoader(), policy);
                FacadeLoader facadeLoader =
                        new FacadeLoader(List.of(facade), layer, getClass().getClassLoader())) {
            full.set(facadeLoader.overlay());
            only.set(facadeLoader.facadeOnlyOverlay());
            try (PluginClassLoader granted =
                            new PluginClassLoader("Full", plugin, layer, List.of(), n -> null);
                    PluginClassLoader tier =
                            new PluginClassLoader("Only", plugin, layer, List.of(), n -> null);
                    PluginClassLoader ungranted =
                            new PluginClassLoader("No", plugin, layer, List.of(), n -> null)) {
                assertThat(granted.loadClass(ParentPolicy.WATCHDOG_CLASS).getClassLoader())
                        .isSameAs(facadeLoader);
                assertThatThrownBy(() -> tier.loadClass(ParentPolicy.WATCHDOG_CLASS))
                        .isInstanceOf(ClassNotFoundException.class);
                assertThatThrownBy(() -> ungranted.loadClass(ParentPolicy.WATCHDOG_CLASS))
                        .isInstanceOf(ClassNotFoundException.class)
                        .hasMessageContaining("nms-plugins");
                // Exactly that name: nothing else of the package.
                assertThatThrownBy(() -> granted.loadClass("org.spigotmc.RestartCommand"))
                        .isInstanceOf(ClassNotFoundException.class)
                        .hasMessage("org.spigotmc.RestartCommand");
            }
        }
    }

    /**
     * ADR-012 amendment: without the grant exactly one Craft name loads, the stub of {@code
     * org.bukkit.craftbukkit.CraftServer}; its members that would reach Minecraft throw a clear
     * error, and every other Craft or Minecraft name still gets the grant hint.
     */
    @Test
    void onlyTheCraftServerNameLoadsWithoutAGrant(@TempDir Path tmp) throws Exception {
        String stubSource =
                "package org.bukkit.craftbukkit; public final class CraftServer {"
                        + " public Object getHandle() { throw new IllegalStateException(\"no NMS access"
                        + " nms-plugins.txt\"); } }";
        Path compiled = jar(tmp, "stub", "org.bukkit.craftbukkit.CraftServer", stubSource);
        Path layerJar = tmp.resolve("layer.jar");
        try (JarOutputStream zip = new JarOutputStream(Files.newOutputStream(layerJar))) {
            zip.putNextEntry(
                    new JarEntry(
                            ParentPolicy.GATE_STUB_RESOURCE_ROOT
                                    + "org/bukkit/craftbukkit/CraftServer.class"));
            zip.write(
                    Files.readAllBytes(
                            tmp.resolve("stub-out/org/bukkit/craftbukkit/CraftServer.class")));
            zip.closeEntry();
        }
        Path plugin = pluginJar(tmp);
        assertThat(compiled).exists();
        try (PluginLayerLoader layer =
                        new PluginLayerLoader(
                                List.of(layerJar),
                                getClass().getClassLoader(),
                                ParentPolicy.standard());
                PluginClassLoader ungranted =
                        new PluginClassLoader("Ungranted", plugin, layer, List.of(), n -> null)) {
            Class<?> stub = ungranted.loadClass(ParentPolicy.GATE_STUB);

            assertThat(stub.getClassLoader()).isSameAs(ungranted);
            assertThatThrownBy(
                            () -> {
                                var ctor = stub.getDeclaredConstructor();
                                ctor.setAccessible(true);
                                try {
                                    stub.getMethod("getHandle").invoke(ctor.newInstance());
                                } catch (java.lang.reflect.InvocationTargetException e) {
                                    throw e.getCause();
                                }
                            })
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("nms-plugins");
            for (String other :
                    List.of(
                            "org.bukkit.craftbukkit.CraftWorld",
                            "org.bukkit.craftbukkit.entity.CraftPlayer",
                            "org.bukkit.craftbukkit.inventory.CraftItemStack",
                            "org.bukkit.craftbukkit.CraftServer$Inner",
                            "net.minecraft.server.MinecraftServer")) {
                assertThatThrownBy(() -> ungranted.loadClass(other))
                        .as(other)
                        .isInstanceOf(ClassNotFoundException.class)
                        .hasMessageContaining("nms-plugins");
            }
        }
    }

    @Test
    void sharedGameLibrariesComeFromTheGameLayerOnlyWhenAsked() throws Exception {
        ParentPolicy plain = ParentPolicy.standard();
        ParentPolicy shared = plain.withShared(ParentPolicy.GAME_LIBRARY_PREFIXES);

        assertThat(plain.shared("com.google.common.collect.Multimap")).isFalse();
        assertThat(shared.shared("com.google.common.collect.Multimap")).isTrue();
        assertThat(shared.shared("com.mojang.brigadier.CommandDispatcher")).isTrue();
        assertThat(shared.shared("com.mojang.authlib.GameProfile")).isFalse();
        assertThat(shared.shared("dev.brms.eris.bridge.GameBridge")).isTrue();
    }
}
