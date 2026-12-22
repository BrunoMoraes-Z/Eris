// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.plugin.descriptor.YamlTreeParser;

/** The binding's descriptor parser, for tests of other packages. */
public final class PaperYaml {

    private PaperYaml() {}

    public static YamlTreeParser parser() {
        return PaperPluginHost.yamlParser();
    }
}
