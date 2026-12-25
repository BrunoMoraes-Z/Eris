// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import dev.brms.eris.bridge.BossBarBridge;
import org.bukkit.NamespacedKey;
import org.bukkit.boss.KeyedBossBar;

/** A bar of the game's {@code /bossbar} list (ADR-053). */
final class ErisKeyedBossBar extends ErisBossBar implements KeyedBossBar {

    private final NamespacedKey key;

    ErisKeyedBossBar(ErisServer server, BossBarBridge bar) {
        super(server, bar);
        this.key = NamespacedKey.fromString(bar.key().orElseThrow());
    }

    @Override
    public NamespacedKey getKey() {
        return key;
    }
}
