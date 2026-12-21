// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin.compat;

import dev.brms.eris.plugin.loader.NmsGrants;
import java.util.Objects;

/**
 * The six {@code [plugins]} keys of ADR-036 as plain data. This module does not read {@code
 * eris.toml}; the platform parses the keys and passes them here.
 *
 * @param nmsAuto {@code nms-auto}: the database and the scan may grant NMS
 * @param nmsPlugins {@code nms-plugins}: force-on
 * @param nmsDeny {@code nms-deny}: never granted, wins over everything
 * @param identityAuto {@code paper-identity-auto}: the database may turn the identity on
 * @param identityPlugins {@code paper-identity}: force-on
 * @param identityDeny {@code paper-identity-deny}: never told it is Paper, wins over everything
 */
public record CompatSettings(
        boolean nmsAuto,
        NmsGrants nmsPlugins,
        NmsGrants nmsDeny,
        boolean identityAuto,
        NmsGrants identityPlugins,
        NmsGrants identityDeny) {

    public CompatSettings {
        Objects.requireNonNull(nmsPlugins, "nmsPlugins");
        Objects.requireNonNull(nmsDeny, "nmsDeny");
        Objects.requireNonNull(identityPlugins, "identityPlugins");
        Objects.requireNonNull(identityDeny, "identityDeny");
    }

    /** Whether any automatic decision is on: only then jars are hashed and looked up. */
    public boolean anyAuto() {
        return nmsAuto || identityAuto;
    }
}
