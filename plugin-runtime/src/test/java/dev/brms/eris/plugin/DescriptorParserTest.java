// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.plugin.descriptor.DescriptorException;
import dev.brms.eris.plugin.descriptor.DescriptorFormat;
import dev.brms.eris.plugin.descriptor.DescriptorParser;
import dev.brms.eris.plugin.descriptor.LoadOrder;
import dev.brms.eris.plugin.descriptor.PluginDependency;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.yaml.snakeyaml.LoaderOptions;
import org.yaml.snakeyaml.Yaml;
import org.yaml.snakeyaml.constructor.SafeConstructor;

class DescriptorParserTest {

    static Map<String, Object> yaml(String text) {
        Yaml yaml = new Yaml(new SafeConstructor(new LoaderOptions()));
        return yaml.load(text);
    }

    static PluginDescriptor bukkit(String text) throws DescriptorException {
        return DescriptorParser.parse(DescriptorFormat.BUKKIT, yaml(text));
    }

    @Test
    void parsesPluginYml() throws Exception {
        PluginDescriptor d =
                bukkit(
                        """
                        name: Hello World
                        main: com.example.Hello
                        version: 1.0
                        api-version: '1.21'
                        author: Ann
                        authors: [Bob]
                        depend: [Core]
                        softdepend: [Extra]
                        loadbefore: [Late]
                        load: STARTUP
                        commands:
                          hello:
                            description: Says hello
                            aliases: [hi, hey]
                            permission: hello.use
                        """);

        assertThat(d.name()).isEqualTo("Hello_World");
        assertThat(d.version()).isEqualTo("1.0");
        assertThat(d.apiVersion()).isEqualTo("1.21");
        assertThat(d.authors()).containsExactly("Bob", "Ann");
        assertThat(d.loadStage().name()).isEqualTo("STARTUP");
        assertThat(d.dependencies())
                .containsExactly(
                        new PluginDependency("Core", LoadOrder.BEFORE, true, true, false),
                        new PluginDependency("Extra", LoadOrder.BEFORE, false, true, false),
                        new PluginDependency("Late", LoadOrder.AFTER, false, false, false));
        assertThat(d.commands().get("hello").aliases()).containsExactly("hi", "hey");
        assertThat(d.commands().get("hello").permission()).isEqualTo("hello.use");
        assertThat(d.commands().get("hello").usage()).isEmpty();
    }

    @Test
    void parsesPaperPluginYml() throws Exception {
        PluginDescriptor d =
                DescriptorParser.parse(
                        DescriptorFormat.PAPER,
                        yaml(
                                """
                                name: Paperish
                                main: com.example.Main
                                version: '2'
                                api-version: '1.21'
                                bootstrapper: com.example.Boot
                                loader: com.example.Loader
                                dependencies:
                                  bootstrap:
                                    Reg: {load: BEFORE}
                                  server:
                                    Core: {load: AFTER, required: false, join-classpath: false}
                                    Other: {}
                                """));

        assertThat(d.bootstrapper()).isEqualTo("com.example.Boot");
        assertThat(d.loader()).isEqualTo("com.example.Loader");
        assertThat(d.dependencies())
                .containsExactly(
                        new PluginDependency("Reg", LoadOrder.BEFORE, true, true, true),
                        new PluginDependency("Core", LoadOrder.AFTER, false, false, false),
                        new PluginDependency("Other", LoadOrder.OMIT, true, true, false));
    }

    @Test
    void rejectsInvalidDescriptors() {
        assertThatThrownBy(() -> bukkit("main: a.B\nversion: 1"))
                .isInstanceOf(DescriptorException.class)
                .hasMessageContaining("name");
        assertThatThrownBy(() -> bukkit("name: a/b\nmain: a.B\nversion: 1"))
                .hasMessageContaining("invalid characters");
        assertThatThrownBy(() -> bukkit("name: a\nversion: 1")).hasMessageContaining("main");
        assertThatThrownBy(() -> bukkit("name: a\nmain: org.bukkit.X\nversion: 1"))
                .hasMessageContaining("org.bukkit");
        assertThatThrownBy(() -> bukkit("name: a\nmain: a.B")).hasMessageContaining("version");
        assertThatThrownBy(() -> bukkit("name: a\nmain: a.B\nversion: 1\nload: NEVER"))
                .hasMessageContaining("STARTUP");
        assertThatThrownBy(() ->
                        DescriptorParser.parse(
                                DescriptorFormat.PAPER,
                                yaml(
                                        "name: a\nmain: a.B\nversion: 1\n"
                                                + "dependencies:\n  nope: {}\n")))
                .hasMessageContaining("bootstrap");
    }

    @Test
    void readJarPrefersPaperPluginYml(@TempDir Path tmp) throws Exception {
        Path jar = tmp.resolve("p.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            entry(zip, "plugin.yml", "name: Old\nmain: a.B\nversion: 1\n");
            entry(zip, "paper-plugin.yml", "name: New\nmain: a.B\nversion: 1\n");
        }
        PluginDescriptor d =
                DescriptorParser.readJar(
                        jar, in -> yaml(new String(in.readAllBytes(), StandardCharsets.UTF_8)));

        assertThat(d.name()).isEqualTo("New");
        assertThat(d.format()).isEqualTo(DescriptorFormat.PAPER);
    }

    @Test
    void readJarWithoutDescriptorFails(@TempDir Path tmp) throws Exception {
        Path jar = tmp.resolve("p.jar");
        try (OutputStream out = Files.newOutputStream(jar);
                ZipOutputStream zip = new ZipOutputStream(out)) {
            entry(zip, "readme.txt", "x");
        }
        assertThatThrownBy(() -> DescriptorParser.readJar(jar, in -> Map.of()))
                .isInstanceOf(DescriptorException.class)
                .hasMessageContaining("neither");
    }

    static void entry(ZipOutputStream zip, String name, String content) throws IOException {
        zip.putNextEntry(new ZipEntry(name));
        new ByteArrayInputStream(content.getBytes(StandardCharsets.UTF_8)).transferTo(zip);
        zip.closeEntry();
    }

    @Test
    void keepsThePermissionsSectionAndDefaultForTheBinding() throws Exception {
        PluginDescriptor d =
                DescriptorParser.parse(
                        DescriptorFormat.PAPER,
                        yaml(
                                """
                                name: P
                                main: com.example.P
                                version: 1
                                defaultPermission: true
                                permissions:
                                  p.use:
                                    description: Use it
                                    default: not op
                                  p.admin:
                                    children:
                                      p.use: true
                                """));

        assertThat(d.permissionDefault()).isEqualTo("true");
        assertThat(d.permissions()).containsOnlyKeys("p.use", "p.admin");
        assertThat(((Map<?, ?>) d.permissions().get("p.use")).get("default")).isEqualTo("not op");
    }
}
