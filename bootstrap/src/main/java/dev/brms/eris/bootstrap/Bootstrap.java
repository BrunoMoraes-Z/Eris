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
        this.release = release;
        this.server = new ServerDirectory(serverDirectory);
        this.downloader = downloader;
        this.installer = installer;
        this.launchers = launchers;
        this.platform = platform;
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
        Optional<LaunchRequest.PlatformEntry> entry = platformEntry(options);
        LaunchRequest request =
                new LaunchRequest(
                        server.root(),
                        release.minecraft(),
                        release.neoForge(),
                        options.serverArguments(),
                        entry);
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
    private Optional<LaunchRequest.PlatformEntry> platformEntry(Options options) {
        if (options.noPlatform()) {
            return Optional.empty();
        }
        if (platform.isEmpty()) {
            out.println(
                    "[Eris] This build has no embedded platform; starting official NeoForge only.");
            return Optional.empty();
        }
        return Optional.of(new PlatformExtractor(server).ensureExtracted(platform.get()));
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
