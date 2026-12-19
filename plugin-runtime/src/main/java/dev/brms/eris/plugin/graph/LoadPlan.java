// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.graph;

import dev.brms.eris.plugin.descriptor.PluginDescriptor;
import java.util.List;
import java.util.Map;

/**
 * The result of planning a set of plugins.
 *
 * @param order the plugins that can load, dependencies first
 * @param rejected plugin name to the reason it cannot load
 */
public record LoadPlan(List<PluginDescriptor> order, Map<String, String> rejected) {

    public LoadPlan {
        order = List.copyOf(order);
        rejected = Map.copyOf(rejected);
    }
}
