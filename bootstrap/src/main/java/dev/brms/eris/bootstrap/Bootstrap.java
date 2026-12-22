// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.LaunchRequest;
import dev.brms.eris.bootstrap.core.PreparePlan;
import dev.brms.eris.bootstrap.core.PreparePlanner;
import dev.brms.eris.bootstrap.core.PrepareState;
import dev.brms.eris.bootstrap.core.ReleaseManifest;
import dev.brms.eris.bootstrap.core.ServerLauncher;
import dev.brms.eris.meta.Banner;
import dev.brms.eris.meta.BannerInfo;
import dev.brms.eris.meta.ErisVersion;
import java.io.PrintStream;
import java.nio.file.Path;
import java.time.Clock;
import java.util.List;
import java.util.Optional;

/**
 * The bootstrap flow: banner, checks, prepare, launch. All I/O goes through ports and the
 * constructor arguments, so tests run the whole flow with fakes.
 */
public final class Bootstrap {

    private final ReleaseManifest release;
    private final ServerDirectory server;
    private final ArtifactDownloader downloader;
    private final InstallerRunner installer;
    private final Iterable<ServerLauncher> launchers;
    private final Optional<EmbeddedPlatform> platform;
    private final Optional<EmbeddedPlatform.Content> sparkJar;
    private final ErisVersion version;
    private final int runningJava;
    private final Clock clock;
    private final PrintStream out;

    public Bootstrap(
            ReleaseManifest release,
            Path serverDirectory,
            ArtifactDownloader downloader,
            InstallerRunner installer,
            Iterable<ServerLauncher> launchers,
            Optional<EmbeddedPlatform> platform,
            ErisVersion version,
            int runningJavaMajor,
            Clock clock,
            PrintStream out) {
        this(
                release,
                serverDirectory,
                downloader,
                installer,
                launchers,
                platform,
                Optional.empty(),
                version,
                runningJavaMajor,
                clock,
                out);
    }

    /**
     * @param sparkJar the bytes of the embedded spark jar (ADR-021); empty when this build has none
     */
    public Bootstrap(
            ReleaseManifest release,
            Path serverDirectory,
            ArtifactDownloader downloader,
            InstallerRunner installer,
            Iterable<ServerLauncher> launchers,
            Optional<EmbeddedPlatform> platform,
            Optional<EmbeddedPlatform.Content> sparkJar,
            ErisVersion version,
            int runningJavaMajor,
            Clock clock,
            PrintStream out) {
        this.release = release;
        this.server = new ServerDirectory(serverDirectory);
        this.downloader = downloader;
        this.installer = installer;
        this.launchers = launchers;
        this.platform = platform;
        this.sparkJar = sparkJar;
        this.version = version;
        this.runningJava = runningJavaMajor;
        this.clock = clock;
        this.out = out;
    }

    /**
     * Runs the flow.
     *
     * @throws ErisException for every failure the user should see with its exit code
     */
    public void run(List<String> args) {
        Options options = Options.parse(args);
        if (!options.noBanner()) {
            out.println(
                    Banner.render(version, BannerInfo.of(release.minecraft(), release.neoForge())));
            out.println();
        }
        if (runningJava < release.javaMajor()) {
            throw new ErisException.UnsupportedJava(runningJava, release.javaMajor());
        }
        server.requireUsable();

        ContentCache cache = new ContentCache(server.cacheDir());
        StaleFiles.clean(server, List.of(release.serverJar(), release.installer()));
        RuntimeInspector inspector = new RuntimeInspector(server, cache, clock);

        if (options.verify()) {
            verify(inspector);
            return;
        }
        prepare(options, cache, inspector);
        if (options.prepareOnly()) {
            out.println("[Eris] Runtime is prepared.");
            return;
        }
        launch(options);
    }

    /**
     * The provider of the Spigot plugin mappings (ADR-017), empty when this release pins none. It
     * does nothing until its {@code reobfTiny()} is called.
     */
    public Optional<PaperMappingsProvider> mappingsProvider() {
        return release.paperMappings()
                .map(pin ->
                        new PaperMappingsProvider(
                                server,
                                downloader,
                                pin,
                                release.serverJar(),
                                new SparkOffer(server, out).settings(),
                                out));
    }

    private void verify(RuntimeInspector inspector) {
        PrepareState state = inspector.inspect(release, RuntimeInspector.Mode.FULL);
        PreparePlan plan = PreparePlanner.plan(release, state); // Throws on modified files.
        if (!plan.upToDate() || state.lock().isEmpty()) {
            throw new ErisException.RuntimeNotPrepared(
                    "The runtime is not prepared for this release (missing or outdated lock or"
                            + " files). Start Eris or use --eris-prepare-only.");
        }
        out.println(
                "[Eris] Verified "
                        + state.lock().get().files().size()
                        + " files against .eris/lock.json");
    }

    private void prepare(Options options, ContentCache cache, RuntimeInspector inspector) {
        PrepareState state = inspector.inspect(release, RuntimeInspector.Mode.FAST);
        PreparePlan plan = PreparePlanner.plan(release, state);
        if (plan.upToDate()) {
            return;
        }
        new Preparer(server, cache, downloader, installer, inspector, out).execute(plan);
    }

    private void launch(Options options) {
        ServerLauncher launcher = findLauncher();
        if (!options.noPlatform()) {
            // --eris-no-platform is the official start: Eris touches no configuration file.
            // A file in the wrong encoding stops here, before the setup step can only warn.
            java.nio.file.Path toml = server.root().resolve("eris.toml");
            if (java.nio.file.Files.isRegularFile(toml)) {
                ErisTomlText.read(toml);
            }
            new ErisConfigSetup(server, out).run();
        }
        List<LaunchRequest.PlatformEntry> entries = platformEntries(options);
        // Building the supplier does no I/O: the provider acts only when the platform calls it.
        // Without the platform nobody asks for mappings, and building the provider would read
        // eris.toml, which the official start never does.
        java.util.function.Supplier<Optional<java.nio.file.Path>> mappings =
                options.noPlatform()
                        ? LaunchRequest.NO_MAPPINGS
                        : mappingsProvider()
                                .<java.util.function.Supplier<Optional<java.nio.file.Path>>>map(
                                        provider -> provider::reobfTiny)
                                .orElse(LaunchRequest.NO_MAPPINGS);
        LaunchRequest request =
                new LaunchRequest(
                        server.root(),
                        release.minecraft(),
                        release.neoForge(),
                        options.serverArguments(),
                        entries,
                        mappings);
        try {
            launcher.launch(request);
        } catch (ErisException e) {
            throw e;
        } catch (Exception e) {
            throw new ErisException.LaunchFailed("The server failed to start: " + e, e);
        }
    }

    /**
     * --eris-no-platform: nothing is extracted and the request has no platform (parity with the
     * official start). A jar built without a platform behaves the same and says so once.
     */
    private List<LaunchRequest.PlatformEntry> platformEntries(Options options) {
        if (options.noPlatform()) {
            return List.of();
        }
        if (platform.isEmpty()) {
            out.println(
                    "[Eris] This build has no embedded platform; starting official NeoForge only.");
            return List.of();
        }
        List<LaunchRequest.PlatformEntry> entries = new java.util.ArrayList<>();
        entries.add(new PlatformExtractor(server).ensureExtracted(platform.get()));
        // The bundled spark is part of the platform: --eris-no-platform drops it too (parity with
        // the official start), and [spark] enabled = false drops only it (ADR-021).
        if (release.spark().isPresent() && sparkJar.isPresent()) {
            SparkOffer offer = new SparkOffer(server, out);
            offer.offer(
                            release.spark().get(),
                            sparkJar.get(),
                            offer.settings(),
                            new DirectoryModsFolder(server.root().resolve("mods")))
                    .ifPresent(entries::add);
        }
        return entries;
    }

    private ServerLauncher findLauncher() {
        List<String> found = new java.util.ArrayList<>();
        try {
            for (ServerLauncher launcher : launchers) {
                if (launcher.minecraftVersion().equals(release.minecraft())) {
                    return launcher;
                }
                found.add(launcher.minecraftVersion());
            }
        } catch (java.util.ServiceConfigurationError e) {
            throw new ErisException.LaunchFailed("A server launcher could not be loaded: " + e, e);
        }
        throw new ErisException.LauncherNotFound(
                "No server launcher for Minecraft "
                        + release.minecraft()
                        + " is in this jar"
                        + (found.isEmpty() ? "" : " (found launchers for " + found + ")")
                        + ". This build is incomplete.");
    }
}
