// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.UUID;
import org.bukkit.metadata.MetadataStoreBase;

/**
 * In-memory player metadata keyed by UUID, so it survives a relog like Paper's {@code
 * PlayerMetadataStore}. The API's {@link MetadataStoreBase} does the storing, plugin invalidation
 * and removal; only the key is defined here.
 */
final class ErisPlayerMetadata extends MetadataStoreBase<UUID> {

    @Override
    protected String disambiguate(UUID subject, String metadataKey) {
        return subject + ":" + metadataKey;
    }
}
