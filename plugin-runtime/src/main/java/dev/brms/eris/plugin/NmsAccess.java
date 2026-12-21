// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.plugin;

import dev.brms.eris.plugin.compat.CompatDecisions;
import dev.brms.eris.plugin.loader.FacadeLoader;
import dev.brms.eris.plugin.loader.NmsGrants;
import java.util.Objects;

/**
 * What the platform hands the plugin binding when the CraftBukkit facade is active (ADR-012,
 * ADR-013). It exists only when at least one plugin is granted NMS access; a server without grants
 * passes nothing and never builds any of it.
 *
 * <p>{@code serverHandle} is the live Minecraft server as an opaque object: the binding cannot name
 * Minecraft types, and the {@code bridge-api} contract has no server handle yet (architect
 * follow-up). Only the facade casts it.
 *
 * @param facade the loader of the facade classes; the binding discovers the facade service there
 * @param serverHandle the {@code MinecraftServer}, opaque
 * @param grants the plugins that may see Minecraft
 * @param decisions the ADR-036 decisions of this start (carries the one SHA-256 per jar), or null
 */
public record NmsAccess(
        FacadeLoader facade, Object serverHandle, NmsGrants grants, CompatDecisions decisions) {

    /** Access without a compatibility pass (tests, admin lists only). */
    public NmsAccess(FacadeLoader facade, Object serverHandle, NmsGrants grants) {
        this(facade, serverHandle, grants, null);
    }

    public NmsAccess {
        Objects.requireNonNull(facade, "facade");
        Objects.requireNonNull(serverHandle, "serverHandle");
        Objects.requireNonNull(grants, "grants");
    }
}
