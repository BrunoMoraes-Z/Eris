// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import dev.brms.eris.bootstrap.core.LaunchRequest;
import dev.brms.eris.bootstrap.core.ServerLauncher;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Manual smoke entry: starts an installed server through the {@link ServerLauncher} found by {@link
 * ServiceLoader}. Arguments: server directory, then server arguments.
 */
public final class SmokeMain {

    private SmokeMain() {}

    public static void main(String[] args) throws Exception {
        Path serverDirectory = Path.of(args[0]);
        List<String> serverArguments = Arrays.asList(args).subList(1, args.length);
        ServerLauncher launcher =
                ServiceLoader.load(ServerLauncher.class).stream()
                        .map(ServiceLoader.Provider::get)
                        .filter(l -> l.minecraftVersion().equals("1.21.1"))
                        .findFirst()
                        .orElseThrow(
                                () -> new IllegalStateException("No ServerLauncher for 1.21.1"));
        launcher.launch(
                new LaunchRequest(
                        serverDirectory,
                        "1.21.1",
                        "21.1.268",
                        serverArguments,
                        java.util.List.of()));
    }
}
