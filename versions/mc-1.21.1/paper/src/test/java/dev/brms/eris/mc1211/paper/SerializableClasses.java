// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.file.FileSystem;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;
import org.bukkit.configuration.serialization.ConfigurationSerializable;
import org.bukkit.configuration.serialization.ConfigurationSerialization;

/** Finds classes a configuration file would name by something else than Paper's type name. */
final class SerializableClasses {

    private static final Set<String> PAPER_NAMES =
            Set.of(
                    "org.bukkit.inventory.ItemStack",
                    "ItemMeta",
                    "Player",
                    "PlayerProfile",
                    // The component objects inside an ItemMeta.
                    "Food",
                    "FoodEffect",
                    "Tool",
                    "ToolRule",
                    "JukeboxPlayable");

    private SerializableClasses() {}

    /** Every concrete serializable class of the code source of {@code anchor} with another name. */
    static List<String> leaks(Class<?> anchor) throws IOException, URISyntaxException {
        Path source = Path.of(anchor.getProtectionDomain().getCodeSource().getLocation().toURI());
        if (Files.isDirectory(source)) {
            return scan(source, anchor.getClassLoader());
        }
        try (FileSystem jar =
                FileSystems.newFileSystem(URI.create("jar:" + source.toUri()), Map.of())) {
            return scan(jar.getPath("/"), anchor.getClassLoader());
        }
    }

    private static List<String> scan(Path root, ClassLoader loader) throws IOException {
        List<String> leaks = new ArrayList<>();
        int serializable = 0;
        List<Path> files;
        try (Stream<Path> walk = Files.walk(root)) {
            files = walk.filter(p -> p.toString().endsWith(".class")).toList();
        }
        for (Path file : files) {
            String name = root.relativize(file).toString().replace('\\', '/').replace('/', '.');
            name = name.substring(0, name.length() - ".class".length());
            if (name.endsWith("-info")) {
                continue;
            }
            Class<?> type;
            try {
                type = Class.forName(name, false, loader);
            } catch (ClassNotFoundException | LinkageError e) {
                throw new IllegalStateException("Cannot load " + name, e);
            }
            if (!ConfigurationSerializable.class.isAssignableFrom(type)
                    || type.isInterface()
                    || java.lang.reflect.Modifier.isAbstract(type.getModifiers())) {
                continue;
            }
            serializable++;
            String alias =
                    ConfigurationSerialization.getAlias(
                            type.asSubclass(ConfigurationSerializable.class));
            if (!PAPER_NAMES.contains(alias)) {
                leaks.add(name + " -> " + alias);
            }
        }
        if (serializable == 0) {
            leaks.add("no serializable class found under " + root);
        }
        return leaks;
    }
}
