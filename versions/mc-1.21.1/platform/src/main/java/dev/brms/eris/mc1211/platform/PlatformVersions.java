// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import dev.brms.eris.meta.ErisVersion;
import net.minecraft.SharedConstants;
import net.neoforged.fml.ModList;

/** The versions of the running platform, read from the live runtime and never typed by hand. */
record PlatformVersions(String eris, String minecraft, String neoForge, String java) {

    static PlatformVersions detect() {
        String neoForge =
                ModList.get()
                        .getModContainerById("neoforge")
                        .map(container -> container.getModInfo().getVersion().toString())
                        .orElse("unknown");
        return new PlatformVersions(
                ErisVersion.current().value(),
                SharedConstants.getCurrentVersion().getName(),
                neoForge,
                Runtime.version().toString());
    }

    /** The lines of {@code /eris version}. */
    String describe() {
        return "Eris "
                + eris
                + " | Minecraft "
                + minecraft
                + " | NeoForge "
                + neoForge
                + " | Java "
                + java;
    }
}
