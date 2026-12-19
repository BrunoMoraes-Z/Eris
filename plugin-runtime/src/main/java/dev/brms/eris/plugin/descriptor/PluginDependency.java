// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.descriptor;

/**
 * A relationship to another plugin.
 *
 * @param name the other plugin's name (or a name it provides)
 * @param load where the other plugin loads relative to the declaring plugin
 * @param required whether the declaring plugin cannot load without it
 * @param joinClasspath whether the declaring plugin may load the other plugin's classes
 * @param bootstrap whether it was declared in the {@code bootstrap} section of a paper plugin
 */
public record PluginDependency(
        String name, LoadOrder load, boolean required, boolean joinClasspath, boolean bootstrap) {}
