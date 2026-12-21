// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.ParentPolicy;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * ADR-035 Amendment E: {@code org.spigotmc.SpigotConfig} loads for the plugin the policy names (in
 * practice ProtocolLib) and for no other, and is not an identity marker or an NMS grant.
 */
class SpigotConfigMarkerTest {

    private static final String SPIGOT = ParentPolicy.SPIGOT_CONFIG_STUB;

    private static Path layerJar(Path tmp) throws IOException {
        Path src = tmp.resolve("src/org/spigotmc/SpigotConfig.java");
        Files.createDirectories(src.getParent());
        Files.writeString(
                src,
                "package org.spigotmc; public class SpigotConfig { public SpigotConfig() {} }",
                StandardCharsets.UTF_8);
        Path out = Files.createDirectories(tmp.resolve("out"));
        assertThat(
                        ToolProvider.getSystemJavaCompiler()
                                .run(null, null, null, "-d", out.toString(), src.toString()))
                .isZero();
        Path jar = tmp.resolve("layer.jar");
        try (JarOutputStream zip = new JarOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(
                    new JarEntry(
                            ParentPolicy.GATE_STUB_RESOURCE_ROOT
                                    + "org/spigotmc/SpigotConfig.class"));
            zip.write(Files.readAllBytes(out.resolve("org/spigotmc/SpigotConfig.class")));
            zip.closeEntry();
        }
        return jar;
    }

    private static Path pluginJar(Path tmp) throws IOException {
        Path jar = tmp.resolve("plugin.jar");
        try (JarOutputStream zip = new JarOutputStream(Files.newOutputStream(jar))) {
            zip.putNextEntry(new JarEntry("plugin.yml"));
            zip.write("name: P\n".getBytes(StandardCharsets.UTF_8));
            zip.closeEntry();
        }
        return jar;
    }

    @Test
    void onlyTheNamedPluginSeesTheStubAndItDoesNotLeak(@TempDir Path tmp) throws Exception {
        ParentPolicy policy = ParentPolicy.standard().withSpigotConfig("ProtocolLib"::equals);
        Path plugin = pluginJar(tmp);
        Map<String, PluginClassLoader> registry = new HashMap<>();
        try (PluginLayerLoader layer =
                new PluginLayerLoader(
                        List.of(layerJar(tmp)), getClass().getClassLoader(), policy)) {
            PluginClassLoader yes =
                    new PluginClassLoader("ProtocolLib", plugin, layer, List.of(), registry::get);
            registry.put("ProtocolLib", yes);
            PluginClassLoader other =
                    new PluginClassLoader("Floodgate", plugin, layer, List.of(), registry::get);
            PluginClassLoader dependent =
                    new PluginClassLoader(
                            "Dependent", plugin, layer, List.of("ProtocolLib"), registry::get);
            PluginClassLoader global =
                    new PluginClassLoader("Global", plugin, layer, List.of(), registry::get);
            global.globalGroup(() -> List.of(yes));
            try {
                Class<?> stub = yes.loadClass(SPIGOT);
                assertThat(stub.getClassLoader()).isSameAs(yes);
                assertThat(stub.getDeclaredFields()).isEmpty();
                for (PluginClassLoader no : List.of(other, dependent, global)) {
                    assertThatThrownBy(() -> no.loadClass(SPIGOT))
                            .isInstanceOf(ClassNotFoundException.class);
                }
                assertThatThrownBy(() -> layer.loadClass(SPIGOT))
                        .isInstanceOf(ClassNotFoundException.class);
                // Only that name; it is neither identity nor an NMS grant.
                assertThatThrownBy(() -> yes.loadClass("org.spigotmc.Other"))
                        .isInstanceOf(ClassNotFoundException.class);
                assertThatThrownBy(() -> yes.loadClass("com.destroystokyo.paper.PaperConfig"))
                        .isInstanceOf(ClassNotFoundException.class);
                assertThatThrownBy(() -> yes.loadClass("net.minecraft.server.MinecraftServer"))
                        .isInstanceOf(ClassNotFoundException.class)
                        .hasMessageContaining("nms-plugins");
            } finally {
                yes.close();
                other.close();
                dependent.close();
                global.close();
            }
        }
    }

    @Test
    void withoutADecisionNoPluginSeesIt(@TempDir Path tmp) throws Exception {
        Path plugin = pluginJar(tmp);
        try (PluginLayerLoader layer =
                        new PluginLayerLoader(
                                List.of(layerJar(tmp)),
                                getClass().getClassLoader(),
                                ParentPolicy.standard());
                PluginClassLoader loader =
                        new PluginClassLoader("ProtocolLib", plugin, layer, List.of(), n -> null)) {
            assertThat(ParentPolicy.standard().spigotConfig("ProtocolLib")).isFalse();
            assertThatThrownBy(() -> loader.loadClass(SPIGOT))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }
}
