// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.descriptor;

/** Which descriptor file a plugin was described by. */
public enum DescriptorFormat {
    /** {@code paper-plugin.yml}. */
    PAPER("paper-plugin.yml"),
    /** {@code plugin.yml} (Bukkit). */
    BUKKIT("plugin.yml");

    private final String fileName;

    DescriptorFormat(String fileName) {
        this.fileName = fileName;
    }

    /** The file name inside the plugin jar. */
    public String fileName() {
        return fileName;
    }
}
