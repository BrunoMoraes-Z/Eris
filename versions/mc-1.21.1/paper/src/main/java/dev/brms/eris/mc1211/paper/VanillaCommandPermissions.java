// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;
import org.bukkit.permissions.Permission;
import org.bukkit.permissions.PermissionDefault;

/**
 * Paper's permission tree for the vanilla commands (ADR-014, Amendment F): {@code minecraft}, its
 * child {@code minecraft.command} and one {@code minecraft.command.<name>} per command. Names and
 * defaults are the facts of Paper 1.21.1 ({@code CraftDefaultPermissions} and {@code
 * CommandPermissions}); the descriptions are Eris's. Paper's {@code minecraft.nbt.*}, {@code
 * minecraft.debugstick*}, {@code minecraft.commandblock} and {@code minecraft.admin.*} are not
 * declared, because Eris does not enforce them.
 */
final class VanillaCommandPermissions {

    static final String TOP = "minecraft";
    static final String ROOT = "minecraft.command";
    private static final String PREFIX = ROOT + ".";

    /** Commands everybody may use; every other one is an operator default. */
    static final List<String> EVERYONE = List.of("help", "me", "msg", "teammsg", "trigger");

    private static final List<String> OPERATORS =
            List.of(
                    "advancement",
                    "attribute",
                    "ban",
                    "ban-ip",
                    "banlist",
                    "bossbar",
                    "clear",
                    "clone",
                    "damage",
                    "data",
                    "datapack",
                    "debug",
                    "defaultgamemode",
                    "deop",
                    "difficulty",
                    "effect",
                    "enchant",
                    "execute",
                    "experience",
                    "fill",
                    "fillbiome",
                    "forceload",
                    "function",
                    "gamemode",
                    "gamerule",
                    "give",
                    "item",
                    "jfr",
                    "kick",
                    "kill",
                    "list",
                    "locate",
                    "loot",
                    "op",
                    "pardon",
                    "pardon-ip",
                    "particle",
                    "perf",
                    "place",
                    "playsound",
                    "random",
                    "recipe",
                    "reload",
                    "return",
                    "ride",
                    "save-all",
                    "save-off",
                    "save-on",
                    "say",
                    "schedule",
                    "scoreboard",
                    "seed",
                    "selector",
                    "setblock",
                    "setidletimeout",
                    "setworldspawn",
                    "spawnpoint",
                    "spectate",
                    "spreadplayers",
                    "stop",
                    "stopsound",
                    "summon",
                    "tag",
                    "team",
                    "teleport",
                    "tellraw",
                    "tick",
                    "time",
                    "title",
                    "transfer",
                    "weather",
                    "whitelist",
                    "worldborder");

    private VanillaCommandPermissions() {}

    /** Every declared name, the two parents included. */
    static List<String> names() {
        return Stream.concat(
                        Stream.of(TOP, ROOT),
                        Stream.concat(EVERYONE.stream(), OPERATORS.stream())
                                .map(name -> PREFIX + name))
                .toList();
    }

    /**
     * Declares the tree. A name that is already defined, by a plugin or by eris.toml, keeps that
     * definition and is a child all the same, as on Paper.
     */
    static void register(ErisServer server) {
        List<Permission> leaves = new ArrayList<>();
        for (String name : EVERYONE) {
            leaves.add(command(name, PermissionDefault.TRUE));
        }
        for (String name : OPERATORS) {
            leaves.add(command(name, PermissionDefault.OP));
        }
        server.erisPluginManager()
                .addCorePermissions(
                        new Permission(TOP, "Vanilla utilities and commands"),
                        new Permission(ROOT, "All vanilla commands"),
                        leaves);
    }

    private static Permission command(String name, PermissionDefault value) {
        String description =
                name.equals("selector")
                        ? "Allows the use of target selectors"
                        : "Allows the use of /" + name;
        return new Permission(PREFIX + name, description, value);
    }
}
