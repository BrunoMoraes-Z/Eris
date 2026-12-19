// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import dev.brms.eris.bootstrap.core.json.Json;
import dev.brms.eris.bootstrap.core.json.JsonException;
import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
                    roots);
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
        return Json.write(root);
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
}
