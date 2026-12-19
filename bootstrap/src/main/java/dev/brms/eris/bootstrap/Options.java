// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import java.util.ArrayList;
import java.util.List;

/**
 * The command line, split into Eris options (prefix {@code --eris-}) and server arguments, which
 * are passed on untouched and in order.
 *
 * @param prepareOnly download, install and verify, then exit
 * @param verify check the prepared runtime against the lock with full hashes, then exit
 * @param noPlatform start official NeoForge without the Eris platform
 * @param noBanner do not print the banner
 * @param serverArguments everything that is not an Eris option
 */
public record Options(
        boolean prepareOnly,
        boolean verify,
        boolean noPlatform,
        boolean noBanner,
        List<String> serverArguments) {

    private static final String PREFIX = "--eris-";

    public Options {
        serverArguments = List.copyOf(serverArguments);
    }

    /**
     * @throws ErisException.UsageError for an unknown {@code --eris-} option or a conflicting pair
     */
    public static Options parse(List<String> args) {
        boolean prepareOnly = false;
        boolean verify = false;
        boolean noPlatform = false;
        boolean noBanner = false;
        List<String> server = new ArrayList<>();
        for (String arg : args) {
            switch (arg) {
                case "--eris-prepare-only" -> prepareOnly = true;
                case "--eris-verify" -> verify = true;
                case "--eris-no-platform" -> noPlatform = true;
                case "--eris-no-banner" -> noBanner = true;
                default -> {
                    if (arg.startsWith(PREFIX)) {
                        throw new ErisException.UsageError(
                                "Unknown option '"
                                        + arg
                                        + "'. Eris options: --eris-prepare-only, --eris-verify,"
                                        + " --eris-no-platform, --eris-no-banner");
                    }
                    server.add(arg);
                }
            }
        }
        if (prepareOnly && verify) {
            throw new ErisException.UsageError(
                    "--eris-prepare-only and --eris-verify cannot be combined");
        }
        return new Options(prepareOnly, verify, noPlatform, noBanner, server);
    }
}
