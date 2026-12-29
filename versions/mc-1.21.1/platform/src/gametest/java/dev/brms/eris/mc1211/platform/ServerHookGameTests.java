// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import com.mojang.authlib.GameProfile;
import dev.brms.eris.bridge.LoginResult;
import dev.brms.eris.bridge.ServerHooks;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.TickEnd;
import dev.brms.eris.bridge.TickStart;
import dev.brms.eris.bridge.WhitelistEntry;
import dev.brms.eris.bridge.WhitelistToggle;
import dev.brms.eris.mc1211.platform.bridge.LoginFlow;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.players.IpBanListEntry;
import net.minecraft.server.players.PlayerList;
import net.minecraft.server.players.UserBanListEntry;
import net.minecraft.server.players.UserWhiteListEntry;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * In-game tests of the server and whitelist hooks of ADR-070, observed through the bridge; the
 * Paper events on top are covered by the binding tests and the Paper differential. Every test
 * changes state of the whole server, so each one does it within one tick and restores it.
 */
@GameTestHolder(ErisPlatform.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ServerHookGameTests {

    private ServerHookGameTests() {}

    private static void require(GameTestHelper helper, boolean condition, String message) {
        if (!condition) {
            helper.fail(message);
        }
    }

    private static MinecraftServer server(GameTestHelper helper) {
        return helper.getLevel().getServer();
    }

    private static ServerHooks hooks() {
        return PluginService.bridge().serverInfo().hooks();
    }

    /** The start and the end of a tick carry the game's number, and stop with the subscription. */
    @GameTest(template = "empty", timeoutTicks = 100)
    public static void tickHooksCarryTheGamesTickNumber(GameTestHelper helper) {
        List<TickStart> starts = new ArrayList<>();
        List<TickEnd> ends = new ArrayList<>();
        List<Integer> counts = new ArrayList<>();
        MinecraftServer server = server(helper);
        Subscription start =
                hooks().tickStart()
                        .subscribe(t -> {
                            starts.add(t);
                            counts.add(server.getTickCount());
                        });
        Subscription end = hooks().tickEnd().subscribe(ends::add);
        helper.runAfterDelay(
                5,
                () -> {
                    start.close();
                    end.close();
                    int seen = starts.size();
                    require(helper, seen >= 4, "tick starts seen: " + seen);
                    require(helper, ends.size() >= 4, "tick ends seen: " + ends.size());
                    for (int i = 0; i < seen; i++) {
                        require(
                                helper,
                                starts.get(i).tick() == counts.get(i),
                                "start carries " + starts.get(i).tick() + ", " + counts.get(i));
                    }
                    for (TickEnd ended : ends) {
                        require(
                                helper,
                                starts.stream().anyMatch(s -> s.tick() == ended.tick()),
                                "an end without its start: " + ended);
                        require(helper, ended.millis() >= 0, "negative duration: " + ended);
                        require(
                                helper,
                                ended.nanosLeft() < server.tickRateManager().nanosecondsPerTick(),
                                "more time left than a tick has: " + ended);
                    }
                    helper.runAfterDelay(
                            3,
                            () -> {
                                require(helper, starts.size() == seen, "still heard after close");
                                helper.succeed();
                            });
                });
    }

    /** Switching the whitelist is told before it changes. */
    @GameTest(template = "empty")
    public static void whitelistToggleIsToldBeforeTheChange(GameTestHelper helper) {
        PlayerList list = server(helper).getPlayerList();
        boolean before = list.isUsingWhitelist();
        List<WhitelistToggle> heard = new ArrayList<>();
        List<Boolean> at = new ArrayList<>();
        Subscription subscription =
                hooks().whitelistToggle()
                        .subscribe(t -> {
                            heard.add(t);
                            at.add(list.isUsingWhitelist());
                        });
        try {
            list.setUsingWhiteList(!before);
        } finally {
            subscription.close();
            list.setUsingWhiteList(before);
        }
        require(helper, heard.equals(List.of(new WhitelistToggle(!before))), "heard " + heard);
        require(helper, at.equals(List.of(before)), "the state had changed already");
        require(helper, !PlatformHooks.WHITELIST_TOGGLE.active(), "the switch stayed on");
        helper.succeed();
    }

    /** A refused add or removal leaves the list as it was, and each edit asks exactly once. */
    @GameTest(template = "empty")
    public static void refusedWhitelistEditsChangeNothing(GameTestHelper helper) {
        PlayerList list = server(helper).getPlayerList();
        GameProfile refused = new GameProfile(UUID.randomUUID(), "WlRefused");
        GameProfile kept = new GameProfile(UUID.randomUUID(), "WlKept");
        list.getWhiteList().add(new UserWhiteListEntry(kept));
        List<String> asked = new ArrayList<>();
        Subscription subscription =
                hooks().whitelistEntry()
                        .subscribe((WhitelistEntry entry) -> {
                            asked.add(entry.profile().name() + " " + entry.added());
                            entry.cancelled(true);
                        });
        try {
            list.getWhiteList().add(new UserWhiteListEntry(refused));
            list.getWhiteList().remove(kept);
            list.getWhiteList().remove(new UserWhiteListEntry(kept));
            require(helper, !list.getWhiteList().isWhiteListed(refused), "a refused add was made");
            require(helper, list.getWhiteList().isWhiteListed(kept), "a refused removal was made");
            require(
                    helper,
                    asked.equals(List.of("WlRefused true", "WlKept false", "WlKept false")),
                    "asked " + asked);
        } finally {
            subscription.close();
            list.getWhiteList().remove(kept);
        }
        helper.succeed();
    }

    /**
     * The whitelist listeners decide during the configuration phase's check alone: they let an
     * unlisted player in, refuse a listed one with their own message, and neither lifts a ban.
     */
    @GameTest(template = "empty")
    public static void whitelistListenersDecideTheLoginCheckAlone(GameTestHelper helper) {
        PlayerList list = server(helper).getPlayerList();
        boolean before = list.isUsingWhitelist();
        GameProfile unlisted = new GameProfile(UUID.randomUUID(), "WlUnlisted");
        GameProfile listed = new GameProfile(UUID.randomUUID(), "WlListed");
        GameProfile banned = new GameProfile(UUID.randomUUID(), "WlBanned");
        var address = new InetSocketAddress("127.0.0.1", 1);
        var bannedAddress = new InetSocketAddress("10.9.8.7", 1);
        list.getWhiteList().add(new UserWhiteListEntry(listed));
        list.getBans().add(new UserBanListEntry(banned));
        list.getIpBans().add(new IpBanListEntry("10.9.8.7"));
        List<String> asked = new ArrayList<>();
        Subscription subscription =
                hooks().whitelistCheck()
                        .subscribe(check -> {
                            String name = check.profile().name();
                            asked.add(name + " " + check.allowed());
                            if (name.equals("WlListed")) {
                                check.allowed(false);
                                check.messageJson("{\"text\":\"not today\"}");
                            } else {
                                check.allowed(true);
                            }
                        });
        try {
            list.setUsingWhiteList(true);
            require(helper, LoginFlow.defersVerdict(), "the first check is not held back");
            require(
                    helper,
                    list.canPlayerLogin(address, unlisted) != null && asked.isEmpty(),
                    "a check outside the configuration phase asked the plugins: " + asked);

            LoginFlow.Verdict let = LoginFlow.check(() -> list.canPlayerLogin(address, unlisted));
            // The GameTest server holds one player, and other tests' players may still be online.
            require(
                    helper,
                    let.refusal() == null || let.result() == LoginResult.KICK_FULL,
                    "the unlisted player was refused: " + let);

            LoginFlow.Verdict no = LoginFlow.check(() -> list.canPlayerLogin(address, listed));
            require(helper, no.result() == LoginResult.KICK_WHITELIST, "kind " + no.result());
            require(
                    helper,
                    no.refusal() != null && no.refusal().getString().equals("not today"),
                    "message " + no.refusal());

            LoginFlow.Verdict ban = LoginFlow.check(() -> list.canPlayerLogin(address, banned));
            require(helper, ban.result() == LoginResult.KICK_BANNED, "ban lifted: " + ban);

            LoginFlow.Verdict ipBan =
                    LoginFlow.check(() -> list.canPlayerLogin(bannedAddress, unlisted));
            require(helper, ipBan.result() == LoginResult.KICK_BANNED, "IP ban lifted: " + ipBan);

            require(
                    helper,
                    asked.equals(List.of("WlUnlisted false", "WlListed true", "WlUnlisted false")),
                    "asked " + asked);
        } finally {
            subscription.close();
            list.setUsingWhiteList(before);
            list.getWhiteList().remove(listed);
            list.getBans().remove(banned);
            list.getIpBans().remove("10.9.8.7");
        }
        LoginFlow.Verdict idle =
                LoginFlow.check(() -> Component.translatable("multiplayer.disconnect.server_full"));
        require(helper, idle.result() == LoginResult.KICK_FULL, "verdict " + idle.result());
        helper.succeed();
    }
}
