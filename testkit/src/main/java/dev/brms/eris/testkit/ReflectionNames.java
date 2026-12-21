// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Generates the {@code names.properties} of the reflection fixture from the real {@code reobf.tiny}
 * that ships inside the Paper jar (ADR-017 Amendment C, section 5). The file is read at test time
 * only: no mapping data is committed, and the fixture jar holds none until {@link #withNames} adds
 * the generated resource to a copy of it.
 *
 * <p>The tiny v2 file has two namespaces here, Mojang then Spigot. A class line is {@code
 * c<TAB>mojang<TAB>spigot}; a member line below it is {@code
 * <TAB>f|m<TAB>descriptor<TAB>mojang<TAB>spigot}.
 */
public final class ReflectionNames {

    /** Where Paper keeps the file inside its server jar. */
    public static final String ENTRY = "META-INF/mappings/reobf.tiny";

    private final Map<String, String> classes = new HashMap<>();
    private final Map<String, String> members = new HashMap<>();

    private ReflectionNames() {}

    /** Reads the file of a Paper server jar. */
    public static ReflectionNames fromPaperJar(Path paperJar) throws IOException {
        try (ZipFile zip = new ZipFile(paperJar.toFile())) {
            ZipEntry entry = zip.getEntry(ENTRY);
            if (entry == null) {
                throw new IOException(ENTRY + " is not in " + paperJar);
            }
            try (InputStream in = zip.getInputStream(entry)) {
                return parse(new String(in.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
    }

    /** Parses tiny v2 text (Mojang column, Spigot column). */
    public static ReflectionNames parse(String text) throws IOException {
        ReflectionNames names = new ReflectionNames();
        try (BufferedReader reader = new BufferedReader(new java.io.StringReader(text))) {
            String header = reader.readLine();
            if (header == null || !header.startsWith("tiny\t2\t")) {
                throw new IOException("Not a tiny v2 file: " + header);
            }
            String current = null;
            String line;
            while ((line = reader.readLine()) != null) {
                String[] columns = line.split("\t");
                if (columns.length >= 3 && columns[0].equals("c")) {
                    current = columns[1];
                    names.classes.put(current, columns[2]);
                } else if (current != null && columns.length >= 5 && columns[0].isEmpty()) {
                    String kind = columns[1];
                    if (kind.equals("f") || kind.equals("m")) {
                        names.members.putIfAbsent(
                                key(kind, current, columns[3], columns[2]), columns[4]);
                    }
                }
            }
        }
        return names;
    }

    private static String key(String kind, String owner, String mojangName, String descriptor) {
        return kind + ' ' + owner + ' ' + mojangName + ' ' + descriptor;
    }

    /** The Spigot name (dotted) of a class given by its Mojang internal name. */
    public String spigotClass(String mojangInternalName) {
        String spigot = classes.get(mojangInternalName);
        if (spigot == null) {
            throw new IllegalArgumentException(
                    "No such class in the mappings: " + mojangInternalName);
        }
        return spigot.replace('/', '.');
    }

    /** The Spigot name of a field; {@code descriptor} is the Mojang-namespace field descriptor. */
    public String spigotField(String ownerInternalName, String mojangName, String descriptor) {
        return member("f", ownerInternalName, mojangName, descriptor);
    }

    /** The Spigot name of a method; {@code descriptor} is the Mojang-namespace descriptor. */
    public String spigotMethod(String ownerInternalName, String mojangName, String descriptor) {
        return member("m", ownerInternalName, mojangName, descriptor);
    }

    private String member(String kind, String owner, String name, String descriptor) {
        String spigot = members.get(key(kind, owner, name, descriptor));
        if (spigot == null) {
            throw new IllegalArgumentException(
                    "No such member in the mappings: " + owner + "#" + name + " " + descriptor);
        }
        return spigot;
    }

    /**
     * The properties the fixture reads. The chosen members all differ between the two namespaces,
     * so a lookup by the Spigot name only succeeds when the name is mapped.
     */
    public Properties fixtureProperties() {
        String level = "net/minecraft/world/level/Level";
        String serverLevel = "net/minecraft/server/level/ServerLevel";
        String blockPos = "net/minecraft/core/BlockPos";
        String craftServer = spigotClass("org/bukkit/craftbukkit/CraftServer");
        Properties properties = new Properties();
        properties.setProperty("class.level", spigotClass(level));
        properties.setProperty("class.blockpos", spigotClass(blockPos));
        // org.bukkit.craftbukkit.<token>.CraftServer
        String[] segments = craftServer.split("\\.");
        properties.setProperty("cb.token", segments[segments.length - 2]);
        properties.setProperty("field.declared", spigotField(serverLevel, "emptyTime", "I"));
        properties.setProperty(
                "field.inherited",
                spigotField(level, "random", "Lnet/minecraft/util/RandomSource;"));
        // Phase 2 (Lookup, bootstrap methods, method references): public members of public
        // classes that are accessible without privateLookupIn or setAccessible.
        properties.setProperty(
                "class.randomsource", spigotClass("net/minecraft/util/RandomSource"));
        properties.setProperty(
                "class.resourcekey", spigotClass("net/minecraft/resources/ResourceKey"));
        properties.setProperty("class.mth", spigotClass("net/minecraft/util/Mth"));
        properties.setProperty(
                "class.stringrep", spigotClass("net/minecraft/util/StringRepresentable"));
        properties.setProperty(
                "field.static",
                spigotField(level, "OVERWORLD", "Lnet/minecraft/resources/ResourceKey;"));
        properties.setProperty(
                "method.static", spigotMethod("net/minecraft/util/Mth", "floor", "(F)I"));
        properties.setProperty(
                "method.sam",
                spigotMethod(
                        "net/minecraft/util/StringRepresentable",
                        "getSerializedName",
                        "()Ljava/lang/String;"));
        properties.setProperty("method.declared", spigotMethod(serverLevel, "getSeed", "()J"));
        properties.setProperty("method.inherited", spigotMethod(level, "getGameTime", "()J"));
        properties.setProperty(
                "method.params",
                spigotMethod(
                        level,
                        "getBlockState",
                        "(Lnet/minecraft/core/BlockPos;)"
                                + "Lnet/minecraft/world/level/block/state/BlockState;"));
        return properties;
    }

    /** The properties as the text of a {@code .properties} file, without the date comment. */
    public static String text(Properties properties) throws IOException {
        StringWriter out = new StringWriter();
        new java.util.TreeMap<>(properties).forEach((k, v) -> out.write(k + "=" + v + "\n"));
        return out.toString();
    }

    /**
     * Copies {@code fixtureJar} to {@code target} and adds {@code names.properties} to the copy.
     */
    public static Path withNames(Path fixtureJar, Path target, Properties properties)
            throws IOException {
        Files.createDirectories(target.getParent());
        Files.copy(fixtureJar, target, StandardCopyOption.REPLACE_EXISTING);
        try (FileSystem zip = FileSystems.newFileSystem(target, (ClassLoader) null)) {
            Files.writeString(zip.getPath("names.properties"), text(properties));
        }
        return target;
    }
}
