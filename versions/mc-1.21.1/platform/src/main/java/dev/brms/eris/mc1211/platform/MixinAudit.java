// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Records which Eris Mixins Mixin actually applied, so {@code /eris status} and tests can prove the
 * chain works. Written by the Mixin config plugin at class-transform time, never by a hook.
 */
public final class MixinAudit {

    private static final Set<String> APPLIED = ConcurrentHashMap.newKeySet();

    private MixinAudit() {}

    /** Records that {@code mixinClass} was applied to {@code targetClass}. */
    public static void applied(String targetClass, String mixinClass) {
        APPLIED.add(simple(mixinClass) + " -> " + targetClass);
    }

    /** Whether at least one application of {@code mixinSimpleName} was recorded. */
    public static boolean isApplied(String mixinSimpleName) {
        return APPLIED.stream().anyMatch(entry -> entry.startsWith(mixinSimpleName + " -> "));
    }

    /** One-line summary for {@code /eris status}. */
    static String describe() {
        return "mixins applied: " + new TreeSet<>(APPLIED);
    }

    // --- ADR-031 wraps --------------------------------------------------------------------

    private static final String COMMON = "net.neoforged.neoforge.common.CommonHooks";
    private static final String EVENTS = "net.neoforged.neoforge.event.EventHooks";
    private static final String SECTION =
            "net.minecraft.world.level.entity.PersistentEntitySectionManager";

    /** One expected wrap: the handler of {@code FinalVeto*Mixin} on one method of its target. */
    private record Wrap(String target, String handler, String method, String desc, String what) {}

    private static List<Wrap> wraps() {
        return List.of(
                new Wrap(COMMON, "finalBreak", "fireBlockBreak", "", "block breaks"),
                new Wrap(COMMON, "finalDrops", "handleBlockDrops", "", "block drops"),
                new Wrap(COMMON, "finalCancel", "onServerChatSubmittedEvent", "", "chat"),
                new Wrap(COMMON, "finalCancel", "onEntityIncomingDamage", "", "damage"),
                new Wrap(COMMON, "finalInteract", "onRightClickBlock", "", "block clicks"),
                new Wrap(COMMON, "finalInteract", "onLeftClickBlock", "", "block clicks"),
                new Wrap(COMMON, "finalInteract", "onItemRightClick", "", "item use"),
                new Wrap(COMMON, "finalInteractEntity", "onInteractEntity", "", "entity clicks"),
                new Wrap(
                        COMMON,
                        "finalInteractEntity",
                        "onInteractEntityAt",
                        "Vec3",
                        "entity clicks"),
                new Wrap(COMMON, "finalToss", "onPlayerTossEvent", "", "item drops"),
                new Wrap(EVENTS, "finalPlace", "onBlockPlace", "", "block placement"),
                new Wrap(EVENTS, "finalPlace", "onMultiBlockPlace", "", "block placement"),
                new Wrap(EVENTS, "finalCancel", "onEntityTeleportCommand", "", "teleports"),
                new Wrap(
                        EVENTS,
                        "finalCancel",
                        "onEntityTeleportSpreadPlayersCommand",
                        "",
                        "teleports"),
                new Wrap(EVENTS, "finalCancel", "onEnderTeleport", "", "teleports"),
                new Wrap(EVENTS, "finalCancel", "onEnderPearlLand", "", "teleports"),
                new Wrap(EVENTS, "finalCancel", "onChorusFruitTeleport", "", "teleports"),
                new Wrap(EVENTS, "finalCancel", "onPistonMovePre", "", "piston moves"),
                new Wrap(EVENTS, "finalExplosion", "onExplosionDetonate", "", "explosions"),
                new Wrap(EVENTS, "finalPickup", "fireItemPickupPre", "", "item pickups"),
                new Wrap(SECTION, "finalSpawn", "addEntity", "", "entity spawns"));
    }

    private static final java.util.Map<String, org.objectweb.asm.tree.ClassNode> WATCHED =
            new ConcurrentHashMap<>();
    private static volatile WrapCheck lastCheck;

    /** The outcome of {@link #checkWraps}: how many wraps were inspected, which are missing. */
    public record WrapCheck(int checked, List<String> unapplied) {}

    /**
     * Keeps the node of a class an ADR-031 wrap targets. MixinExtras applies the wraps after the
     * config plugin's {@code postApply}, to this same node, so they can only be inspected later.
     */
    public static void watch(
            String targetClass, String mixinClass, org.objectweb.asm.tree.ClassNode node) {
        if (mixinClass.contains("FinalVeto")
                || mixinClass.endsWith("PlayerListJoinMixin")
                || mixinClass.endsWith("ServerScoreboardViewersMixin")) {
            WATCHED.put(targetClass, node);
        }
    }

    /**
     * Inspects the kept nodes once (ADR-031): the wraps are {@code require = 0} so that a mod that
     * replaces one of the {@code post} calls cannot stop the server from booting, which means a
     * wrap that did not apply must be reported here. One WARN per missing wrap names the hook and
     * says its plugin cancels are not final against mods. A class that was never loaded is not
     * inspected. The nodes are released afterwards.
     */
    public static WrapCheck checkWraps(org.slf4j.Logger logger) {
        List<String> unapplied = new java.util.ArrayList<>();
        int checked = 0;
        for (Wrap wrap : wraps()) {
            org.objectweb.asm.tree.ClassNode node = WATCHED.get(wrap.target());
            if (node == null) {
                continue;
            }
            checked++;
            if (!isWrapped(node, wrap)) {
                String name = simple(wrap.target()) + "." + wrap.method();
                unapplied.add(name);
                logger.warn(
                        "Eris could not wrap {} (another mod changed that call): plugin cancels"
                                + " of {} are not final against mods on this server (ADR-031)",
                        name,
                        wrap.what());
            }
        }
        org.objectweb.asm.tree.ClassNode players = WATCHED.get(PLAYER_LIST);
        if (players != null) {
            String problem = joinWrapProblem(players);
            if (problem != null) {
                unapplied.add("PlayerList.placeNewPlayer");
                logger.warn(
                        "Eris could not wrap the join line of PlayerList.placeNewPlayer ({}):"
                                + " plugins cannot change the join message on this server"
                                + " (ADR-034)",
                        problem);
            }
        }
        org.objectweb.asm.tree.ClassNode scoreboard = WATCHED.get(SERVER_SCOREBOARD);
        if (scoreboard != null) {
            scoreboardSends = countScoreboardSends(scoreboard);
            if (scoreboardSends != SCOREBOARD_SENDS) {
                unapplied.add("ServerScoreboard sends");
                logger.warn(
                        "Eris wrapped {} of the {} sends of the server scoreboard (another mod"
                                + " changed those calls): a player a plugin shows another"
                                + " scoreboard may also receive parts of the main one (ADR-058)",
                        scoreboardSends,
                        SCOREBOARD_SENDS);
            }
        }
        WATCHED.clear();
        WrapCheck result = new WrapCheck(checked, List.copyOf(unapplied));
        lastCheck = result;
        return result;
    }

    /** The outcome of the last {@link #checkWraps}, or {@code null} before it ran. */
    public static WrapCheck lastWrapCheck() {
        return lastCheck;
    }

    private static final String SERVER_SCOREBOARD = "net.minecraft.server.ServerScoreboard";

    /** The {@code broadcastAll} and {@code send} calls of {@code ServerScoreboard} (ADR-058). */
    public static final int SCOREBOARD_SENDS = 13;

    private static volatile int scoreboardSends = -1;

    /** How many of those calls {@link #checkWraps} found wrapped; -1 before it saw the class. */
    public static int wrappedScoreboardSends() {
        return scoreboardSends;
    }

    /**
     * Counted over every method: when another mod wraps the same call, MixinExtras calls the inner
     * handler from a method of its own.
     */
    private static int countScoreboardSends(org.objectweb.asm.tree.ClassNode node) {
        int wrapped = 0;
        for (org.objectweb.asm.tree.MethodNode method : node.methods) {
            for (org.objectweb.asm.tree.AbstractInsnNode insn : method.instructions) {
                if (insn instanceof org.objectweb.asm.tree.MethodInsnNode call
                        && (call.name.endsWith("$eris$broadcast")
                                || call.name.endsWith("$eris$send"))) {
                    wrapped++;
                }
            }
        }
        return wrapped;
    }

    private static final String PLAYER_LIST = "net.minecraft.server.players.PlayerList";

    /**
     * The join line wrap (ADR-034 B) must have replaced exactly one call, and no direct call of the
     * broadcast may remain: a second broadcast in the method means another mod changed it and the
     * held line could be the wrong one. Returns the problem, or {@code null} when it is as
     * expected.
     */
    private static String joinWrapProblem(org.objectweb.asm.tree.ClassNode node) {
        int wrapped = 0;
        int direct = 0;
        boolean found = false;
        for (org.objectweb.asm.tree.MethodNode method : node.methods) {
            if (!method.name.equals("placeNewPlayer")) {
                continue;
            }
            found = true;
            for (org.objectweb.asm.tree.AbstractInsnNode insn : method.instructions) {
                if (!(insn instanceof org.objectweb.asm.tree.MethodInsnNode call)) {
                    continue;
                }
                // The @Local parameter makes MixinExtras call through a "$mixinextras$bridge$"
                // method, so the name only contains the handler's.
                if (call.name.startsWith("wrapOperation$")
                        && call.name.contains("$eris$joinMessage")) {
                    wrapped++;
                } else if (call.name.equals("broadcastSystemMessage")
                        && call.desc.equals("(Lnet/minecraft/network/chat/Component;Z)V")) {
                    direct++;
                }
            }
        }
        if (!found) {
            return "the method is missing";
        }
        if (wrapped == 0) {
            return "the broadcast call was not wrapped";
        }
        if (wrapped != 1 || direct != 0) {
            return "expected one broadcast call, found " + (wrapped + direct);
        }
        return null;
    }

    private static boolean isWrapped(org.objectweb.asm.tree.ClassNode node, Wrap wrap) {
        boolean found = false;
        for (org.objectweb.asm.tree.MethodNode method : node.methods) {
            if (!method.name.equals(wrap.method()) || !method.desc.contains(wrap.desc())) {
                continue;
            }
            found = true;
            boolean wrapped = false;
            for (org.objectweb.asm.tree.AbstractInsnNode insn : method.instructions) {
                if (insn instanceof org.objectweb.asm.tree.MethodInsnNode call
                        && call.name.startsWith("wrapOperation$")
                        && call.name.endsWith("$eris$" + wrap.handler())) {
                    wrapped = true;
                    break;
                }
            }
            if (!wrapped) {
                return false;
            }
        }
        return found;
    }

    private static String simple(String className) {
        return className.substring(className.lastIndexOf('.') + 1);
    }
}
