// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.descriptor;

import java.util.List;
import java.util.Map;

/**
 * A plugin's parsed descriptor. Absent optional text fields are empty strings, never null.
 *
 * @param format which file it was parsed from
 * @param name the unique plugin name
 * @param version the version string
 * @param main the main class name
 * @param apiVersion the declared {@code api-version}, or empty
 * @param description the description, or empty
 * @param authors the authors
 * @param website the website, or empty
 * @param prefix the log prefix, or empty
 * @param loadStage when the plugin loads
 * @param bootstrapper the Paper bootstrapper class, or empty
 * @param loader the Paper plugin loader class, or empty
 * @param dependencies every dependency and ordering relation, including {@code loadbefore}
 * @param provides names this plugin stands in for
 * @param commands the declared commands by name
 */
public record PluginDescriptor(
        DescriptorFormat format,
        String name,
        String version,
        String main,
        String apiVersion,
        String description,
        List<String> authors,
        String website,
        String prefix,
        LoadStage loadStage,
        String bootstrapper,
        String loader,
        List<PluginDependency> dependencies,
        List<String> provides,
        Map<String, CommandSpec> commands) {

    public PluginDescriptor {
        authors = List.copyOf(authors);
        dependencies = List.copyOf(dependencies);
        provides = List.copyOf(provides);
        commands = Map.copyOf(commands);
    }
}
