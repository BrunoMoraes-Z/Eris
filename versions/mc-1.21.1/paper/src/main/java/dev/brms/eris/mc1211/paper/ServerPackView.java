// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.UUID;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import org.bukkit.packs.ResourcePack;

/** The server's own resource pack as Paper's {@code CraftResourcePack} answers it (build 133). */
record ServerPackView(dev.brms.eris.bridge.ResourcePack pack) implements ResourcePack {

    @Override
    public UUID getId() {
        return pack.id();
    }

    @Override
    public String getUrl() {
        return pack.url();
    }

    @Override
    public String getHash() {
        return pack.hash();
    }

    /** Legacy text, empty without a prompt. */
    @Override
    public String getPrompt() {
        return pack.promptJson()
                .map(json ->
                        LegacyComponentSerializer.legacySection()
                                .serialize(GsonComponentSerializer.gson().deserialize(json)))
                .orElse("");
    }

    @Override
    public boolean isRequired() {
        return pack.required();
    }
}
