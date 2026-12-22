// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import dev.brms.eris.plugin.descriptor.DescriptorException;
import dev.brms.eris.plugin.descriptor.DescriptorParser;
import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import dev.brms.eris.plugin.descriptor.YamlTreeParser;
import dev.brms.eris.plugin.graph.DependencyGraph;
import dev.brms.eris.plugin.graph.LoadPlan;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Which jars of the plugin directory will load, and in what order: descriptors, refused built-ins,
 * duplicate names and the dependency plan. {@link PluginRuntime} loads from it and the
 * compatibility pass of ADR-036 decides grants from it, so the two cannot disagree. It logs
 * nothing: the messages come back as {@link Note}s.
 */
public final class PluginDiscovery {

    /** One message for the log, in the order found. */
    public record Note(System.Logger.Level level, String message, Throwable cause) {}

    /**
     * @param plan the load order, and the plugins rejected for their dependencies
     * @param jars the jar of each descriptor name (exact case)
     * @param notes refused built-ins, duplicates and invalid jars
     */
    public record Result(LoadPlan plan, Map<String, Path> jars, List<Note> notes) {}

    private PluginDiscovery() {}

    /** Reads every {@code *.jar} of {@code directory}; none when it does not exist. */
    public static Result discover(Path directory, YamlTreeParser yaml, Collection<BuiltIn> builtIns)
            throws IOException {
        Map<String, Path> jars = new LinkedHashMap<>();
        List<PluginDescriptor> descriptors = new ArrayList<>();
        List<Note> notes = new ArrayList<>();
        List<Path> candidates = new ArrayList<>();
        if (Files.isDirectory(directory)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory, "*.jar")) {
                stream.forEach(candidates::add);
            }
        }
        Collections.sort(candidates);
        for (Path jar : candidates) {
            try {
                PluginDescriptor descriptor = DescriptorParser.readJar(jar, yaml);
                BuiltIn refused = refusedBy(descriptor, builtIns);
                if (refused != null) {
                    notes.add(new Note(System.Logger.Level.INFO, refused.refusal(), null));
                } else if (jars.putIfAbsent(descriptor.name(), jar) == null) {
                    descriptors.add(descriptor);
                } else {
                    notes.add(
                            new Note(
                                    System.Logger.Level.ERROR,
                                    "Ambiguous plugin name "
                                            + descriptor.name()
                                            + " in "
                                            + jar.getFileName(),
                                    null));
                }
            } catch (DescriptorException e) {
                notes.add(invalid(jar, e.getMessage(), e.getCause()));
            } catch (OutOfMemoryError | StackOverflowError e) {
                // A hostile descriptor takes its own jar out, not every plugin.
                notes.add(invalid(jar, e.toString(), e));
            }
        }
        LoadPlan plan =
                DependencyGraph.plan(
                        descriptors,
                        builtIns.stream().map(BuiltIn::name).collect(Collectors.toSet()));
        return new Result(plan, jars, notes);
    }

    private static Note invalid(Path jar, String why, Throwable cause) {
        return new Note(
                System.Logger.Level.ERROR,
                "Invalid plugin " + jar.getFileName() + ": " + why,
                cause);
    }

    private static BuiltIn refusedBy(PluginDescriptor descriptor, Collection<BuiltIn> builtIns) {
        for (BuiltIn builtIn : builtIns) {
            if (builtIn.name().equals(descriptor.name())
                    && builtIn.refusedMain().equals(descriptor.main())) {
                return builtIn;
            }
        }
        return null;
    }
}
