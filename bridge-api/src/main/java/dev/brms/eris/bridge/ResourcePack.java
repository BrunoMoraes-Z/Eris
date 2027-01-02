// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A resource pack offered to a client (ADR-072).
 *
 * @param id what the client's answers name
 * @param hash the SHA-1 as 40 lower-case hex digits; empty when unknown
 * @param promptJson the text of the question, a JSON component
 * @param required whether the client must take it or leave
 */
public record ResourcePack(
        UUID id, String url, String hash, Optional<String> promptJson, boolean required) {
    public ResourcePack {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(hash, "hash");
        Objects.requireNonNull(promptJson, "promptJson");
    }
}
