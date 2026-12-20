// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap;

import dev.brms.eris.bootstrap.core.BundledMod;
import dev.brms.eris.bootstrap.core.ErisException;
import dev.brms.eris.bootstrap.core.ErisSettings;
import dev.brms.eris.bootstrap.core.LaunchRequest.PlatformEntry;
import dev.brms.eris.bootstrap.core.ModScan;
import dev.brms.eris.bootstrap.core.ModsFolder;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

/**
 * Decides before launch whether the bundled spark profiler is offered to FML (ADR-021): not when
 * {@code [spark] enabled = false}, not when a jar in {@code mods/} already is the spark mod (the
 * pack's copy wins whatever its version) and not when that cannot be told. Exactly one line is
 * printed per decision.
 */
final class SparkOffer {

    /** Where spark keeps its own configuration. */
    static final String CONFIG = "config/spark/config.json";

    private static final String SEED =
            "{\n"
                    + "  \"_header\": \"spark configuration file - https://spark.lucko.me/docs/Configuration\",\n"
                    + "  \"backgroundProfiler\": false\n"
                    + "}\n";

    private final ServerDirectory server;
    private final PrintStream out;

    SparkOffer(ServerDirectory server, PrintStream out) {
        this.server = server;
        this.out = out;
    }

    /** Reads {@code eris.toml} when it exists; a missing file means the defaults. */
    ErisSettings settings() {
        Path file = server.root().resolve("eris.toml");
        if (!Files.isRegularFile(file)) {
            return ErisSettings.defaults();
        }
        try {
            return ErisSettings.parse(Files.readString(file, StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new ErisException.UsageError("Cannot read " + file + ": " + e);
        }
    }

    /**
     * @return the entry to pass to FML, or empty when the bundled copy is not used
     */
    Optional<PlatformEntry> offer(
            BundledMod mod,
            EmbeddedPlatform.Content jar,
            ErisSettings settings,
            ModsFolder modsFolder) {
        if (!settings.sparkEnabled()) {
            return Optional.empty();
        }
        ModScan.Result scan = ModScan.find(modsFolder, mod.modId());
        if (scan instanceof ModScan.Result.Found found) {
            out.println(
                    "[Eris] INFO "
                            + mod.modId()
                            + " mod found in mods/ ("
                            + found.file()
                            + ", "
                            + found.version()
                            + "): the bundled "
                            + mod.modId()
                            + " "
                            + mod.version()
                            + " is not used.");
            return Optional.empty();
        }
        if (scan instanceof ModScan.Result.Failed failed) {
            out.println(
                    "[Eris] WARN could not check mods/ for "
                            + mod.modId()
                            + " ("
                            + failed.file()
                            + ": "
                            + failed.reason()
                            + "): the bundled "
                            + mod.modId()
                            + " "
                            + mod.version()
                            + " is not used.");
            return Optional.empty();
        }
        PlatformEntry entry = new PlatformExtractor(server).ensureExtracted(mod, jar);
        seedConfig();
        out.println("[Eris] INFO bundled " + mod.modId() + " " + mod.version() + " enabled");
        return Optional.of(entry);
    }

    /** Writes spark's config with the background profiler off, only when the file is absent. */
    private void seedConfig() {
        Path file = server.root().resolve(CONFIG);
        if (Files.exists(file)) {
            return;
        }
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(
                    file,
                    SEED,
                    StandardCharsets.UTF_8,
                    java.nio.file.StandardOpenOption.CREATE_NEW,
                    java.nio.file.StandardOpenOption.WRITE);
        } catch (java.nio.file.FileAlreadyExistsException e) {
            // Created by someone else in between: theirs wins.
        } catch (IOException e) {
            out.println("[Eris] WARN could not write " + CONFIG + ": " + e);
        }
    }
}
