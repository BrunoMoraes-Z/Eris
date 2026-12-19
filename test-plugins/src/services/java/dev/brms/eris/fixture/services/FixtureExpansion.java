// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.fixture.services;

import me.clip.placeholderapi.expansion.PlaceholderExpansion;
import org.bukkit.Bukkit;
import org.bukkit.OfflinePlayer;

/**
 * A PlaceholderAPI expansion that answers from the server API, the way the eCloud "player" and
 * "server" expansions do: PlaceholderAPI ships none of them, so this is what makes placeholders
 * such as the player name, the online count and the player limit observable in a differential run.
 */
final class FixtureExpansion extends PlaceholderExpansion {

    @Override
    public String getIdentifier() {
        return "erisfx";
    }

    @Override
    public String getAuthor() {
        return "Eris";
    }

    @Override
    public String getVersion() {
        return "1.0.0";
    }

    @Override
    public boolean persist() {
        return true;
    }

    @Override
    @SuppressWarnings("deprecation")
    public String onRequest(OfflinePlayer player, String params) {
        return switch (params) {
            case "name" -> player == null ? "none" : String.valueOf(player.getName());
            case "uuid" -> player == null ? "none" : player.getUniqueId().toString();
            case "op" -> player == null ? "none" : String.valueOf(player.isOp());
            case "played" -> player == null ? "none" : String.valueOf(player.hasPlayedBefore());
            case "online" -> String.valueOf(Bukkit.getOnlinePlayers().size());
            case "max" -> String.valueOf(Bukkit.getMaxPlayers());
            case "motd" -> Bukkit.getMotd();
            case "plugins" -> String.valueOf(Bukkit.getPluginManager().getPlugins().length);
            default -> null;
        };
    }
}
