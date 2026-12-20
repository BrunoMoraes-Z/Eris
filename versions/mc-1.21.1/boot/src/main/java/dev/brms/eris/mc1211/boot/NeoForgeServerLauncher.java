// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import dev.brms.eris.bootstrap.core.LaunchChannels;
import dev.brms.eris.bootstrap.core.LaunchRequest;
import dev.brms.eris.bootstrap.core.ServerLauncher;
import java.io.File;
import java.io.IOException;
import java.lang.instrument.Instrumentation;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Starts an installed NeoForge 21.1.268 server in this JVM (ADR-002): replays the installer's
 * argument file, grafts the module-path jars into the boot layer, applies opens/exports and calls
 * {@code BootstrapLauncher.main}.
 */
public final class NeoForgeServerLauncher implements ServerLauncher {

    private static final String BOOTSTRAP_MAIN = "cpw.mods.bootstraplauncher.BootstrapLauncher";

    @Override
    public String minecraftVersion() {
        return "1.21.1";
    }

    @Override
    public void launch(LaunchRequest request) throws Exception {
        requireWorkingDirectory(request.serverDirectory());
        Instrumentation inst =
                BootAgent.instrumentation()
                        .orElseThrow(() ->
                                new IllegalStateException(
                                        "No Instrumentation: the JVM was not started with"
                                                + " Launcher-Agent-Class or -javaagent for "
                                                + BootAgent.class.getName()));

        boolean windows = File.separatorChar == '\\';
        Path argsPath =
                request.serverDirectory()
                        .resolve("libraries/net/neoforged/neoforge")
                        .resolve(request.neoForgeVersion())
                        .resolve(windows ? "win_args.txt" : "unix_args.txt");
        ArgsFile args = readArgs(argsPath, windows);
        if (!args.mainClass().equals(BOOTSTRAP_MAIN)) {
            throw new IllegalStateException(
                    "Unexpected main class in " + argsPath + ": " + args.mainClass());
        }

        List<Path> jars = args.modulePath().stream().map(Path::of).toList();
        BootLayerGraft.graft(inst, jars);
        ModuleAccess.apply(inst, ModuleLayer.boot(), args.addOpens(), args.addExports());
        args.systemProperties().forEach(System::setProperty);

        List<String> programArguments = new ArrayList<>(args.programArguments());
        appendPlatforms(programArguments, request.platforms());
        programArguments.addAll(request.serverArguments());

        publish(request);
        callMain(programArguments.toArray(String[]::new));
    }

    /**
     * Hands the lazy mappings source to the platform through the system properties table (ADR-017
     * Amendment A). Nothing is published for the {@link LaunchRequest#NO_MAPPINGS} default, nor
     * when the plugin runtime cannot exist: the entry is a non-String value in a table that mods
     * may iterate, so a server without plugins must not carry it. The condition mirrors the
     * platform's {@code PluginService.hasJars}: {@code plugins/} under the server directory holds
     * at least one {@code *.jar}. At most one directory listing; the supplier is never called.
     */
    static void publish(LaunchRequest request) {
        if (request.reobfTiny() != LaunchRequest.NO_MAPPINGS
                && hasPluginJars(request.serverDirectory().resolve("plugins"))) {
            System.getProperties().put(LaunchChannels.MAPPINGS_KEY, request.reobfTiny());
        }
    }

    private static boolean hasPluginJars(Path plugins) {
        if (!Files.isDirectory(plugins)) {
            return false;
        }
        try (DirectoryStream<Path> jars = Files.newDirectoryStream(plugins, "*.jar")) {
            return jars.iterator().hasNext();
        } catch (IOException e) {
            return false;
        }
    }

    /**
     * One {@code --fml.mavenRoots} with the distinct roots and one {@code --fml.mods} with every
     * coordinate: both options are comma separated in FML 4.0.45 ({@code
     * FMLServiceProvider.mavenRootsOption} and {@code modsOption} use {@code
     * withValuesSeparatedBy}). With only the platform the arguments are the ones Eris always
     * passed.
     */
    static void appendPlatforms(
            List<String> programArguments, List<LaunchRequest.PlatformEntry> entries) {
        if (entries.isEmpty()) {
            return;
        }
        List<String> roots = new ArrayList<>();
        List<String> coordinates = new ArrayList<>();
        for (LaunchRequest.PlatformEntry entry : entries) {
            String root = entry.mavenRoot().toString();
            if (!roots.contains(root)) {
                roots.add(root);
            }
            coordinates.add(entry.coordinate());
        }
        programArguments.add("--fml.mavenRoots");
        programArguments.add(String.join(",", roots));
        programArguments.add("--fml.mods");
        programArguments.add(String.join(",", coordinates));
    }

    private static void callMain(String[] arguments) throws Exception {
        // BootstrapLauncher is a named module of the (grafted) boot layer, loaded by the
        // application class loader; its public main method is the documented entry point.
        Class<?> main = Class.forName(BOOTSTRAP_MAIN, true, ClassLoader.getSystemClassLoader());
        MethodHandle handle =
                MethodHandles.publicLookup()
                        .findStatic(
                                main, "main", MethodType.methodType(void.class, String[].class));
        try {
            handle.asFixedArity().invoke(arguments);
        } catch (Exception | Error e) {
            throw e;
        } catch (Throwable t) {
            throw new IllegalStateException(t);
        }
    }

    private static void requireWorkingDirectory(Path serverDirectory) throws IOException {
        Path cwd = Path.of("").toAbsolutePath();
        if (!Files.isSameFile(cwd, serverDirectory.toAbsolutePath())) {
            throw new IllegalStateException(
                    "The server directory must be the JVM working directory (Minecraft resolves"
                            + " paths relative to it): working directory is "
                            + cwd
                            + " but the server directory is "
                            + serverDirectory.toAbsolutePath());
        }
    }

    private static ArgsFile readArgs(Path argsPath, boolean windows) throws IOException {
        if (!Files.isRegularFile(argsPath)) {
            throw new IllegalStateException("NeoForge argument file not found: " + argsPath);
        }
        String content = Files.readString(argsPath, StandardCharsets.UTF_8);
        return ArgsFile.parse(content, windows ? ";" : ":");
    }
}
