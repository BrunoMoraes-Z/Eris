// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.loader.NmsGrants;
import dev.brms.eris.plugin.loader.ParentPolicy;
import dev.brms.eris.plugin.loader.PluginClassLoader;
import dev.brms.eris.plugin.loader.PluginLayerLoader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarOutputStream;
import javax.tools.ToolProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Per-plugin Paper identity (ADR-035 item 2): the two marker names load for a plugin listed in
 * {@code [plugins] paper-identity} and for no other, whatever the NMS grant says.
 */
class PaperIdentityTest {

    private static final String CONFIGURATION = "io.papermc.paper.configuration.Configuration";
    private static final String PAPER_CONFIG = "com.destroystokyo.paper.PaperConfig";

    private static Path compile(Path dir, String name, String source) throws IOException {
        Path src = dir.resolve("src").resolve(name.replace('.', '/') + ".java");
        Files.createDirectories(src.getParent());
        Files.writeString(src, source, StandardCharsets.UTF_8);
        Path out = Files.createDirectories(dir.resolve("out"));
        int status =
                ToolProvider.getSystemJavaCompiler()
                        .run(null, null, null, "-d", out.toString(), src.toString());
        assertThat(status).isZero();
        return out.resolve(name.replace('.', '/') + ".class");
    }

    private static Path layerJar(Path tmp) throws IOException {
        Path configuration =
                compile(
                        tmp,
                        CONFIGURATION,
                        "package io.papermc.paper.configuration; public final class Configuration {"
                                + " private Configuration() {} }");
        Path paperConfig =
                compile(
                        tmp,
                        PAPER_CONFIG,
                        "package com.destroystokyo.paper; public class PaperConfig {}");
        Path jar = tmp.resolve("layer.jar");
        try (JarOutputStream zip = new JarOutputStream(Files.newOutputStream(jar))) {
            for (var entry :
                    List.of(
                            java.util.Map.entry(CONFIGURATION, configuration),
                            java.util.Map.entry(PAPER_CONFIG, paperConfig))) {
                zip.putNextEntry(
                        new JarEntry(
                                ParentPolicy.GATE_STUB_RESOURCE_ROOT
                                        + entry.getKey().replace('.', '/')
                                        + ".class"));
                zip.write(Files.readAllBytes(entry.getValue()));
                zip.closeEntry();
            }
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
    void aListedPluginGetsBothMarkersAndAnUnlistedOneDoesNot(@TempDir Path tmp) throws Exception {
        NmsGrants listed = NmsGrants.parse(List.of("SkinsRestorer"));
        ParentPolicy policy = ParentPolicy.standard().withPaperIdentity(listed::granted);
        Path plugin = pluginJar(tmp);
        try (PluginLayerLoader layer =
                        new PluginLayerLoader(
                                List.of(layerJar(tmp)), getClass().getClassLoader(), policy);
                PluginClassLoader yes =
                        new PluginClassLoader(
                                "skinsrestorer", plugin, layer, List.of(), n -> null);
                PluginClassLoader no =
                        new PluginClassLoader("Other", plugin, layer, List.of(), n -> null)) {
            for (String marker : List.of(CONFIGURATION, PAPER_CONFIG)) {
                Class<?> stub = yes.loadClass(marker);
                assertThat(stub.getClassLoader()).as(marker).isSameAs(yes);
                assertThatThrownBy(() -> no.loadClass(marker))
                        .as(marker)
                        .isInstanceOf(ClassNotFoundException.class);
                // Never reachable through the layer or its parent.
                assertThatThrownBy(() -> layer.loadClass(marker))
                        .isInstanceOf(ClassNotFoundException.class);
            }
            // Only those two names: nothing else of Paper's packages is served.
            assertThatThrownBy(() -> yes.loadClass("io.papermc.paper.configuration.Other"))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }

    /** A dependent of a listed plugin does not inherit the marker, and identity is not a grant. */
    @Test
    void theMarkerDoesNotLeakToADependentAndIsNotAnNmsGrant(@TempDir Path tmp) throws Exception {
        NmsGrants listed = NmsGrants.parse(List.of("Listed"));
        ParentPolicy policy = ParentPolicy.standard().withPaperIdentity(listed::granted);
        Path plugin = pluginJar(tmp);
        java.util.Map<String, PluginClassLoader> registry = new java.util.HashMap<>();
        try (PluginLayerLoader layer =
                new PluginLayerLoader(
                        List.of(layerJar(tmp)), getClass().getClassLoader(), policy)) {
            PluginClassLoader yes =
                    new PluginClassLoader("Listed", plugin, layer, List.of(), registry::get);
            registry.put("Listed", yes);
            PluginClassLoader dependent =
                    new PluginClassLoader(
                            "Dependent", plugin, layer, List.of("Listed"), registry::get);
            PluginClassLoader global =
                    new PluginClassLoader("Global", plugin, layer, List.of(), registry::get);
            global.globalGroup(() -> List.of(yes));
            try {
                // The listed plugin defines the stub first; the lookup must still not reach it.
                assertThat(yes.loadClass(CONFIGURATION).getClassLoader()).isSameAs(yes);
                assertThatThrownBy(() -> dependent.loadClass(CONFIGURATION))
                        .isInstanceOf(ClassNotFoundException.class);
                assertThatThrownBy(() -> global.loadClass(PAPER_CONFIG))
                        .isInstanceOf(ClassNotFoundException.class);
                // Listed but not granted: Minecraft stays invisible, with the grant hint.
                assertThatThrownBy(() -> yes.loadClass("net.minecraft.server.MinecraftServer"))
                        .isInstanceOf(ClassNotFoundException.class)
                        .hasMessageContaining("nms-plugins");
            } finally {
                yes.close();
                dependent.close();
                global.close();
            }
        }
    }

    @Test
    void withoutAListNoPluginGetsAMarker(@TempDir Path tmp) throws Exception {
        Path plugin = pluginJar(tmp);
        try (PluginLayerLoader layer =
                        new PluginLayerLoader(
                                List.of(layerJar(tmp)),
                                getClass().getClassLoader(),
                                ParentPolicy.standard());
                PluginClassLoader loader =
                        new PluginClassLoader("P", plugin, layer, List.of(), n -> null)) {
            assertThat(ParentPolicy.standard().paperIdentity("P")).isFalse();
            assertThatThrownBy(() -> loader.loadClass(CONFIGURATION))
                    .isInstanceOf(ClassNotFoundException.class);
            assertThatThrownBy(() -> loader.loadClass(PAPER_CONFIG))
                    .isInstanceOf(ClassNotFoundException.class);
        }
    }
}
