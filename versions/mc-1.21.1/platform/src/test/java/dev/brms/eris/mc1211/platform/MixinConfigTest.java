// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;
import java.io.IOException;
import java.io.StringReader;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.objectweb.asm.AnnotationVisitor;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassVisitor;
import org.objectweb.asm.Opcodes;

/**
 * Every Mixin config of the platform module is valid JSON, lists each class once, lists only
 * classes that exist, and lists every Mixin class. A build passes with a broken config: only the
 * game would notice, at start.
 */
class MixinConfigTest {

    @Test
    void configsDeclaredInTheModMetadataAreTheConfigFiles() throws IOException {
        String toml = Files.readString(resources().resolve("META-INF/neoforge.mods.toml"));
        List<String> declared =
                Pattern.compile("(?m)^\\s*config\\s*=\\s*\"([^\"]+)\"")
                        .matcher(toml)
                        .results()
                        .map(match -> match.group(1))
                        .toList();

        assertThat(declared)
                .isNotEmpty()
                .containsExactlyInAnyOrderElementsOf(
                        configs().stream().map(path -> path.getFileName().toString()).toList());
    }

    @Test
    void theListedClassesAndTheMixinClassesAreTheSame() throws IOException {
        List<String> listed = new ArrayList<>();
        for (Path config : configs()) {
            JsonObject json = parse(config);
            String pkg = json.get("package").getAsString();
            for (String side : List.of("mixins", "client", "server")) {
                if (json.has(side)) {
                    json.getAsJsonArray(side)
                            .forEach(name -> listed.add(pkg + "." + name.getAsString()));
                }
            }
        }

        assertThat(listed).isNotEmpty().doesNotHaveDuplicates();
        // Both directions: a listed class that is missing and a Mixin class that is not listed.
        assertThat(listed).containsExactlyInAnyOrderElementsOf(mixinClasses());
    }

    private static List<Path> configs() throws IOException {
        try (Stream<Path> files = Files.walk(resources())) {
            return files.filter(path -> path.getFileName().toString().endsWith(".mixins.json"))
                    .toList();
        }
    }

    /** Strict: no comments, no unquoted text, no key twice, nothing after the object. */
    private static JsonObject parse(Path config) throws IOException {
        String text = Files.readString(config, StandardCharsets.UTF_8);
        rejectDuplicateKeys(new JsonReader(new StringReader(text)), config);
        JsonReader reader = new JsonReader(new StringReader(text));
        JsonElement json = new Gson().getAdapter(JsonElement.class).read(reader);
        assertThat(reader.peek()).as("end of %s", config).isEqualTo(JsonToken.END_DOCUMENT);
        return json.getAsJsonObject();
    }

    // Gson keeps the last of two equal keys, which would hide half of a badly merged config.
    private static void rejectDuplicateKeys(JsonReader reader, Path config) throws IOException {
        switch (reader.peek()) {
            case BEGIN_OBJECT -> {
                List<String> keys = new ArrayList<>();
                reader.beginObject();
                while (reader.hasNext()) {
                    keys.add(reader.nextName());
                    rejectDuplicateKeys(reader, config);
                }
                reader.endObject();
                assertThat(keys).as("keys of %s", config).doesNotHaveDuplicates();
            }
            case BEGIN_ARRAY -> {
                reader.beginArray();
                while (reader.hasNext()) {
                    rejectDuplicateKeys(reader, config);
                }
                reader.endArray();
            }
            default -> reader.skipValue();
        }
    }

    /** The classes of the production output that carry {@code @Mixin}, read from the bytecode. */
    private static List<String> mixinClasses() throws IOException {
        Path classes;
        try {
            classes =
                    Path.of(
                            MixinAudit.class
                                    .getProtectionDomain()
                                    .getCodeSource()
                                    .getLocation()
                                    .toURI());
        } catch (URISyntaxException e) {
            throw new IOException(e);
        }
        assertThat(classes).isDirectory();
        List<String> mixins = new ArrayList<>();
        try (Stream<Path> files = Files.walk(classes)) {
            for (Path file : files.filter(path -> path.toString().endsWith(".class")).toList()) {
                ClassReader reader = new ClassReader(Files.readAllBytes(file));
                reader.accept(
                        new ClassVisitor(Opcodes.ASM9) {
                            @Override
                            public AnnotationVisitor visitAnnotation(
                                    String descriptor, boolean visible) {
                                if (descriptor.equals("Lorg/spongepowered/asm/mixin/Mixin;")) {
                                    mixins.add(reader.getClassName().replace('/', '.'));
                                }
                                return null;
                            }
                        },
                        ClassReader.SKIP_CODE);
            }
        }
        return mixins;
    }

    /** The directory of the processed resources, which holds the mod metadata. */
    private static Path resources() throws IOException {
        var url = MixinConfigTest.class.getClassLoader().getResource("eris.mixins.json");
        assertThat(url).as("eris.mixins.json on the class path").isNotNull();
        try {
            return Path.of(url.toURI()).getParent();
        } catch (URISyntaxException e) {
            throw new IOException(e);
        }
    }
}
