// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import dev.brms.eris.bootstrap.core.json.Json;
import dev.brms.eris.bootstrap.core.json.JsonException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Reads and writes the release data file ({@code versions/<mc>/release.json}). */
public final class ReleaseManifestJson {

    /** Version of the release data format. */
    public static final int SCHEMA = 1;

    private ReleaseManifestJson() {}

    /**
     * @throws JsonException if the text is not a valid release file
     */
    public static ReleaseManifest parse(String text) {
        Map<String, Object> root = Json.object(Json.parse(text), "release");
        if (Json.number(root, "schema") != SCHEMA) {
            throw new JsonException("Unsupported release schema: " + root.get("schema"));
        }
        List<String> roots = new ArrayList<>();
        for (Object entry : Json.array(Json.field(root, "trackedRoots"), "trackedRoots")) {
            if (!(entry instanceof String s)) {
                throw new JsonException("trackedRoots entries must be strings");
            }
            roots.add(s);
        }
        try {
            return new ReleaseManifest(
                    Json.string(root, "minecraft"),
                    Json.string(root, "neoforge"),
                    Math.toIntExact(Json.number(root, "javaMajor")),
                    component("minecraft-server", Json.object(root.get("serverJar"), "serverJar")),
                    component(
                            "neoforge-installer", Json.object(root.get("installer"), "installer")),
                    roots,
                    bundled(root),
                    paperMappings(root));
        } catch (IllegalArgumentException | ArithmeticException e) {
            if (e instanceof JsonException json) {
                throw json;
            }
            throw new JsonException("Invalid release data: " + e.getMessage());
        }
    }

    public static String write(ReleaseManifest release) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", (long) SCHEMA);
        root.put("minecraft", release.minecraft());
        root.put("neoforge", release.neoForge());
        root.put("javaMajor", (long) release.javaMajor());
        root.put("serverJar", component(release.serverJar()));
        root.put("installer", component(release.installer()));
        root.put("trackedRoots", release.trackedRoots());
        release.spark().ifPresent(spark -> root.put("spark", bundled(spark)));
        release.paperMappings().ifPresent(entry -> root.put("paperMappings", entry(entry)));
        return Json.write(root);
    }

    private static Optional<PinnedEntry> paperMappings(Map<String, Object> root) {
        if (!root.containsKey("paperMappings")) {
            return Optional.empty();
        }
        Map<String, Object> json = Json.object(root.get("paperMappings"), "paperMappings");
        Map<String, Object> archive = Json.object(json.get("archive"), "paperMappings.archive");
        Optional<PinnedComponent> launcher = Optional.empty();
        if (json.containsKey("launcher")) {
            launcher =
                    Optional.of(
                            sha256Component(
                                    "paper-mappings-launcher",
                                    Json.object(json.get("launcher"), "paperMappings.launcher")));
        }
        return Optional.of(
                new PinnedEntry(
                        sha256Component("paper-mappings-source", archive),
                        Json.string(json, "entry"),
                        Checksum.sha256(Json.string(json, "entrySha256")),
                        launcher));
    }

    private static PinnedComponent sha256Component(String id, Map<String, Object> json) {
        return new PinnedComponent(
                id,
                URI.create(Json.string(json, "url")),
                Json.number(json, "size"),
                Checksum.sha256(Json.string(json, "sha256")),
                Json.string(json, "path"));
    }

    private static Map<String, Object> sha256Json(PinnedComponent component) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("url", component.source().toString());
        json.put("size", component.size());
        json.put("sha256", component.checksum().hex());
        json.put("path", component.relativePath());
        return json;
    }

    private static Map<String, Object> entry(PinnedEntry entry) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("archive", sha256Json(entry.archive()));
        entry.launcher().ifPresent(launcher -> json.put("launcher", sha256Json(launcher)));
        json.put("entry", entry.entry());
        json.put("entrySha256", entry.entryChecksum().hex());
        return json;
    }

    private static PinnedComponent component(String id, Map<String, Object> json) {
        return new PinnedComponent(
                id,
                URI.create(Json.string(json, "url")),
                Json.number(json, "size"),
                Checksum.sha1(Json.string(json, "sha1")),
                Json.string(json, "path"));
    }

    private static Map<String, Object> component(PinnedComponent component) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("url", component.source().toString());
        json.put("size", component.size());
        json.put("sha1", component.checksum().hex());
        json.put("path", component.relativePath());
        return json;
    }

    private static Optional<BundledMod> bundled(Map<String, Object> root) {
        if (!root.containsKey("spark")) {
            return Optional.empty();
        }
        Map<String, Object> json = Json.object(root.get("spark"), "spark");
        return Optional.of(
                new BundledMod(
                        "spark",
                        Json.string(json, "version"),
                        Json.string(json, "group"),
                        Json.string(json, "artifact"),
                        URI.create(Json.string(json, "url")),
                        Json.number(json, "size"),
                        Checksum.sha256(Json.string(json, "sha256")),
                        Json.string(json, "sourceCommit")));
    }

    private static Map<String, Object> bundled(BundledMod mod) {
        Map<String, Object> json = new LinkedHashMap<>();
        json.put("version", mod.version());
        json.put("group", mod.mavenGroup());
        json.put("artifact", mod.mavenArtifact());
        json.put("url", mod.source().toString());
        json.put("size", mod.size());
        json.put("sha256", mod.sha256().hex());
        json.put("sourceCommit", mod.sourceCommit());
        return json;
    }
}
