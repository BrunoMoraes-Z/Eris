// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.remap;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class TinyMappingsTest {

    static InputStream fixture() {
        return TinyMappingsTest.class.getResourceAsStream("/remap/fixture.tiny");
    }

    private static InputStream of(String text) {
        return new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void readsClassesFieldsAndMethods() throws IOException {
        TinyMappings tiny = TinyMappings.read(fixture());
        assertThat(tiny.classes()).hasSize(6);
        TinyMappings.ClassEntry level = tiny.classes().get(0);
        assertThat(level.mojangName()).isEqualTo("net/minecraft/world/level/Level");
        assertThat(level.spigotName()).isEqualTo("net/minecraft/world/level/World");
        assertThat(level.fields()).hasSize(2);
        assertThat(level.methods().get(0))
                .isEqualTo(
                        new TinyMappings.Member(
                                "(I)Lnet/minecraft/world/level/block/Block;", "getBlock", "a"));
    }

    @Test
    void skipsCommentsParametersAndHeaderProperties() throws IOException {
        TinyMappings tiny =
                TinyMappings.read(
                        of(
                                "tiny\t2\t0\tmojang+yarn\tspigot\n"
                                        + "\tsome-property\tvalue\n"
                                        + "c\ta/B\ta/C\n"
                                        + "\tc\tclass comment\n"
                                        + "\tm\t(I)V\tfoo\tx\n"
                                        + "\t\tp\t1\tn\tm\n"
                                        + "\t\t\tc\tparameter comment\n"));
        assertThat(tiny.classes()).hasSize(1);
        assertThat(tiny.classes().get(0).methods()).hasSize(1);
        assertThat(tiny.classes().get(0).fields()).isEmpty();
    }

    @Test
    void emptyTargetNameFallsBackToTheFirstNamespace() throws IOException {
        TinyMappings tiny = TinyMappings.read(of("tiny\t2\t0\tmojang+yarn\tspigot\nc\ta/B\t\n"));
        assertThat(tiny.classes().get(0).spigotName()).isEqualTo("a/B");
    }

    @Test
    void unescapesNamesWhenTheHeaderAsksFor() throws IOException {
        TinyMappings tiny =
                TinyMappings.read(
                        of("tiny\t2\t0\tmojang+yarn\tspigot\n\tescaped-names\nc\ta/B\ta/C\\\\D\n"));
        assertThat(tiny.classes().get(0).spigotName()).isEqualTo("a/C\\D");
    }

    @Test
    void rejectsOtherFormatsAndNamespaces() {
        assertThatThrownBy(() -> TinyMappings.read(of("tiny\t1\t0\tmojang+yarn\tspigot\n")))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> TinyMappings.read(of("tiny\t2\t0\tofficial\tintermediary\n")))
                .isInstanceOf(IOException.class);
        assertThatThrownBy(() -> TinyMappings.read(of(""))).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> TinyMappings.read(of("tiny\t2\t0\tmojang+yarn\tspigot\nzzz\n")))
                .isInstanceOf(IOException.class);
    }
}
