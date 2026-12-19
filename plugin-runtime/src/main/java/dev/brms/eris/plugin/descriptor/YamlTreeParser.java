// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.descriptor;

import java.io.IOException;
import java.io.InputStream;
import java.util.Map;

/**
 * Parses YAML into plain {@link Map}, {@link java.util.List} and scalar values. The runtime does
 * not bundle a YAML library: it lives in the plugin layer, so the Paper binding supplies this.
 */
@FunctionalInterface
public interface YamlTreeParser {

    /** Parses a document whose root is a mapping. */
    Map<String, Object> parse(InputStream in) throws IOException;
}
