// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import dev.brms.eris.bootstrap.core.json.Json;
import dev.brms.eris.bootstrap.core.json.JsonException;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Reads and writes {@code .eris/lock.json}. */
public final class LockJson {

    private LockJson() {}

    /**
     * @throws JsonException if the text is not a valid lock
     */
    public static Lock parse(String text) {
        Map<String, Object> root = Json.object(Json.parse(text), "lock");
        if (Json.number(root, "schema") != Lock.SCHEMA) {
            throw new JsonException("Unsupported lock schema: " + root.get("schema"));
        }
        List<Lock.LockedFile> files = new ArrayList<>();
        for (Object entry : Json.array(Json.field(root, "files"), "files")) {
            Map<String, Object> file = Json.object(entry, "files entry");
            try {
                files.add(
                        new Lock.LockedFile(
                                Json.string(file, "path"),
                                Json.number(file, "size"),
                                Json.number(file, "mtime"),
                                Checksum.sha256(Json.string(file, "sha256"))));
            } catch (IllegalArgumentException e) {
                throw new JsonException("Invalid lock entry: " + e.getMessage());
            }
        }
        try {
            return new Lock(
                    Json.string(root, "release"),
                    Instant.parse(Json.string(root, "preparedAt")),
                    files);
        } catch (DateTimeParseException e) {
            throw new JsonException("Invalid 'preparedAt': " + e.getMessage());
        }
    }

    public static String write(Lock lock) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schema", (long) Lock.SCHEMA);
        root.put("release", lock.release());
        root.put("preparedAt", lock.preparedAt().toString());
        List<Object> files = new ArrayList<>();
        for (Lock.LockedFile file : lock.files()) {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("path", file.path());
            entry.put("size", file.size());
            entry.put("mtime", file.modifiedMillis());
            entry.put("sha256", file.sha256().hex());
            files.add(entry);
        }
        root.put("files", files);
        return Json.write(root);
    }
}
