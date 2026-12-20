// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.descriptor;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Maps parsed {@code paper-plugin.yml} and {@code plugin.yml} trees to {@link PluginDescriptor}.
 *
 * <p>Validation follows Bukkit's {@code PluginDescriptionFile.loadMap}: the name must match {@code
 * ^[A-Za-z0-9 _.-]+$} and spaces become underscores, {@code main} and {@code version} are required,
 * and a main class under {@code org.bukkit.} is rejected. Scalars such as {@code version: 1.0} are
 * stringified because YAML parses them as numbers.
 */
public final class DescriptorParser {

    private static final Pattern NAME = Pattern.compile("^[A-Za-z0-9 _.-]+$");
    // The pattern of org.eclipse.aether.artifact.DefaultArtifact.
    private static final Pattern COORDINATE =
            Pattern.compile("([^: ]+):([^: ]+)(:([^: ]*)(:([^: ]+))?)?:([^: ]+)");

    private DescriptorParser() {}

    /** Reads the descriptor of a plugin jar, preferring {@code paper-plugin.yml}. */
    public static PluginDescriptor readJar(Path jar, YamlTreeParser yaml)
            throws DescriptorException {
        try (ZipFile zip = new ZipFile(jar.toFile())) {
            for (DescriptorFormat format : DescriptorFormat.values()) {
                ZipEntry entry = zip.getEntry(format.fileName());
                if (entry != null) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        return parse(format, yaml.parse(in));
                    }
                }
            }
        } catch (IOException | RuntimeException e) {
            throw new DescriptorException("Cannot read the descriptor of " + jar, e);
        }
        throw new DescriptorException(
                jar.getFileName() + " has neither paper-plugin.yml nor plugin.yml");
    }

    /** Maps a parsed descriptor tree. */
    public static PluginDescriptor parse(DescriptorFormat format, Map<String, Object> root)
            throws DescriptorException {
        String name = required(root, "name");
        if (!NAME.matcher(name).matches()) {
            throw new DescriptorException(
                    "name '" + name + "' contains invalid characters (allowed: A-Z a-z 0-9 _ . -)");
        }
        name = name.replace(' ', '_');
        String main = required(root, "main");
        if (main.startsWith("org.bukkit.")) {
            throw new DescriptorException("main may not be within the org.bukkit namespace");
        }
        String version = required(root, "version");

        List<String> authors = new ArrayList<>(stringList(root.get("authors")));
        authors.addAll(stringList(root.get("author")));

        List<PluginDependency> deps = new ArrayList<>();
        String bootstrapper = "";
        String loader = "";
        List<String> libraries = List.of();
        if (format == DescriptorFormat.PAPER) {
            bootstrapper = text(root, "bootstrapper");
            loader = text(root, "loader");
            paperDependencies(root.get("dependencies"), deps);
        } else {
            for (String dep : stringList(root.get("depend"))) {
                deps.add(new PluginDependency(dep, LoadOrder.BEFORE, true, true, false));
            }
            for (String dep : stringList(root.get("softdepend"))) {
                deps.add(new PluginDependency(dep, LoadOrder.BEFORE, false, true, false));
            }
            // Paper reads both keys of plugin.yml (PluginDescriptionFile): the loader class, and
            // the
            // library list unless paper-skip-libraries is "true".
            loader = text(root, "paper-plugin-loader");
            if (!"true".equalsIgnoreCase(text(root, "paper-skip-libraries"))) {
                libraries = libraries(root.get("libraries"));
            }
        }
        // loadbefore: the named plugins must load after this one. Both formats accept the key.
        for (String other : stringList(root.get("loadbefore"))) {
            deps.add(new PluginDependency(other, LoadOrder.AFTER, false, false, false));
        }

        LoadStage stage = LoadStage.POSTWORLD;
        String load = text(root, "load");
        if (!load.isEmpty()) {
            try {
                stage = LoadStage.valueOf(load.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new DescriptorException("load must be STARTUP or POSTWORLD, got " + load);
            }
        }

        return new PluginDescriptor(
                format,
                name,
                version,
                main,
                text(root, "api-version"),
                text(root, "description"),
                authors,
                text(root, "website"),
                text(root, "prefix"),
                stage,
                bootstrapper,
                loader,
                deps,
                stringList(root.get("provides")),
                commands(root.get("commands")),
                permissions(root.get("permissions")),
                text(root, "defaultPermission"),
                libraries);
    }

    private static void paperDependencies(Object node, List<PluginDependency> out)
            throws DescriptorException {
        if (node == null) {
            return;
        }
        if (!(node instanceof Map<?, ?> sections)) {
            throw new DescriptorException("dependencies must be a mapping");
        }
        for (Map.Entry<?, ?> section : sections.entrySet()) {
            String sectionName = String.valueOf(section.getKey());
            if (!sectionName.equals("bootstrap") && !sectionName.equals("server")) {
                throw new DescriptorException(
                        "dependencies." + sectionName + " is not 'bootstrap' or 'server'");
            }
            if (!(section.getValue() instanceof Map<?, ?> entries)) {
                throw new DescriptorException("dependencies." + sectionName + " must be a mapping");
            }
            for (Map.Entry<?, ?> entry : entries.entrySet()) {
                String dep = String.valueOf(entry.getKey());
                Map<?, ?> cfg = entry.getValue() instanceof Map<?, ?> m ? m : Map.of();
                LoadOrder order = LoadOrder.OMIT;
                Object loadValue = cfg.get("load");
                if (loadValue != null) {
                    try {
                        order =
                                LoadOrder.valueOf(
                                        String.valueOf(loadValue).toUpperCase(Locale.ROOT));
                    } catch (IllegalArgumentException e) {
                        throw new DescriptorException(
                                "dependency " + dep + ": load must be BEFORE, AFTER or OMIT");
                    }
                }
                out.add(
                        new PluginDependency(
                                dep,
                                order,
                                flag(cfg.get("required"), true),
                                flag(cfg.get("join-classpath"), true),
                                sectionName.equals("bootstrap")));
            }
        }
    }

    /**
     * Maven coordinates as Maven Resolver's {@code DefaultArtifact} reads them: {@code
     * groupId:artifactId[:extension[:classifier]]:version}, no spaces. Paper fails the plugin at
     * load on a bad one; so does this, at the descriptor.
     */
    private static List<String> libraries(Object node) throws DescriptorException {
        if (node == null) {
            return List.of();
        }
        if (!(node instanceof Iterable<?> items)) {
            throw new DescriptorException("libraries must be a list of coordinates");
        }
        List<String> out = new ArrayList<>();
        for (Object item : items) {
            String coordinate = String.valueOf(item);
            if (!COORDINATE.matcher(coordinate).matches()) {
                throw new DescriptorException(
                        "library '"
                                + coordinate
                                + "' is not groupId:artifactId[:extension[:classifier]]:version");
            }
            try {
                dev.brms.eris.plugin.loader.LibraryCoordinates.requireSafeCoordinate(coordinate);
            } catch (IllegalArgumentException e) {
                throw new DescriptorException(
                        "library '" + coordinate + "' is refused: " + e.getMessage());
            }
            out.add(coordinate);
        }
        return out;
    }

    private static Map<String, Object> permissions(Object node) throws DescriptorException {
        Map<String, Object> out = new LinkedHashMap<>();
        if (node == null) {
            return out;
        }
        if (!(node instanceof Map<?, ?> map)) {
            throw new DescriptorException("permissions must be a mapping");
        }
        map.forEach((key, value) -> out.put(String.valueOf(key), value));
        return out;
    }

    private static Map<String, CommandSpec> commands(Object node) throws DescriptorException {
        Map<String, CommandSpec> out = new LinkedHashMap<>();
        if (node == null) {
            return out;
        }
        if (!(node instanceof Map<?, ?> map)) {
            throw new DescriptorException("commands must be a mapping");
        }
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            String name = String.valueOf(entry.getKey());
            Map<?, ?> cfg = entry.getValue() instanceof Map<?, ?> m ? m : Map.of();
            Map<String, Object> view = new LinkedHashMap<>();
            cfg.forEach((k, v) -> view.put(String.valueOf(k), v));
            out.put(
                    name,
                    new CommandSpec(
                            name,
                            text(view, "description"),
                            text(view, "usage"),
                            stringList(view.get("aliases")),
                            text(view, "permission"),
                            text(view, "permission-message")));
        }
        return out;
    }

    private static String required(Map<String, Object> root, String key)
            throws DescriptorException {
        String value = text(root, key);
        if (value.isEmpty()) {
            throw new DescriptorException(key + " is not defined");
        }
        return value;
    }

    private static String text(Map<String, Object> root, String key) {
        Object value = root.get(key);
        return value == null ? "" : String.valueOf(value);
    }

    private static boolean flag(Object value, boolean fallback) {
        if (value == null) {
            return fallback;
        }
        return value instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(value));
    }

    private static List<String> stringList(Object node) {
        List<String> out = new ArrayList<>();
        if (node instanceof Iterable<?> items) {
            for (Object item : items) {
                out.add(String.valueOf(item));
            }
        } else if (node != null) {
            out.add(String.valueOf(node));
        }
        return out;
    }
}
