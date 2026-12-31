// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.bridge.ServerPing.Listed;
import dev.brms.eris.bridge.ServerPing.Member;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.net.InetSocketAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** The server ping of ADR-069 section 4. */
class ServerPingTest {

    private static final Listed STEVE = new Listed(new UUID(1, 2), "Steve");
    private static final String MOTD = "{\"text\":\"Hi\"}";

    private static ServerPing ping(byte[] icon) {
        return new ServerPing(
                InetSocketAddress.createUnresolved("client", 5000),
                "play.example.org",
                25565,
                767,
                new ServerPing.Answer(MOTD, 1, 20, false, List.of(STEVE), "1.21.1", 767, icon));
    }

    private static List<Member> edits(ServerPing ping) {
        return Arrays.stream(Member.values()).filter(ping::edited).toList();
    }

    @Test
    void startsWithTheGamesAnswerAndWithoutAnEdit() {
        ServerPing ping = ping(new byte[] {1, 2});
        assertThat(ping.hostname()).isEqualTo("play.example.org");
        assertThat(ping.port()).isEqualTo(25565);
        assertThat(ping.clientProtocol()).isEqualTo(767);
        assertThat(ping.motdJson()).isEqualTo(MOTD);
        assertThat(ping.online()).isEqualTo(1);
        assertThat(ping.max()).isEqualTo(20);
        assertThat(ping.hidePlayers()).isFalse();
        assertThat(ping.sample()).containsExactly(STEVE);
        assertThat(ping.versionName()).isEqualTo("1.21.1");
        assertThat(ping.protocol()).isEqualTo(767);
        assertThat(ping.iconPng()).containsExactly(1, 2);
        assertThat(ping.cancelled()).isFalse();
        assertThat(ping.edited()).isFalse();
    }

    @Test
    void everyWriteMarksItsOwnMemberOnly() {
        ServerPing ping = ping(null);
        ping.motdJson("\"Bye\"");
        assertThat(edits(ping)).containsExactly(Member.MOTD);
        ping = ping(null);
        ping.online(0);
        assertThat(edits(ping)).containsExactly(Member.ONLINE);
        ping = ping(null);
        ping.max(5);
        assertThat(edits(ping)).containsExactly(Member.MAX);
        ping = ping(null);
        ping.hidePlayers(true);
        assertThat(edits(ping)).containsExactly(Member.HIDE_PLAYERS);
        ping = ping(null);
        ping.sample(List.of());
        assertThat(edits(ping)).containsExactly(Member.SAMPLE);
        ping = ping(null);
        ping.versionName("Eris");
        assertThat(edits(ping)).containsExactly(Member.VERSION_NAME);
        ping = ping(null);
        ping.protocol(-1);
        assertThat(edits(ping)).containsExactly(Member.PROTOCOL);
        ping = ping(null);
        ping.iconPng(new byte[] {3});
        assertThat(edits(ping)).containsExactly(Member.ICON);
        assertThat(ping.edited()).isTrue();
    }

    @Test
    void anEqualValueIsNoEditAndRestoringTakesTheEditBack() {
        ServerPing ping = ping(new byte[] {1, 2});
        ping.motdJson(MOTD);
        ping.sample(new ArrayList<>(List.of(new Listed(new UUID(1, 2), "Steve"))));
        ping.iconPng(new byte[] {1, 2});
        assertThat(ping.edited()).isFalse();
        ping.online(7);
        ping.online(1);
        assertThat(ping.edited()).isFalse();
    }

    @Test
    void aCancelIsNoEdit() {
        ServerPing ping = ping(null);
        ping.cancelled(true);
        assertThat(ping.cancelled()).isTrue();
        assertThat(ping.edited()).isFalse();
    }

    @Test
    void theIconAndTheSampleAreCopies() {
        byte[] icon = {1, 2};
        ServerPing ping = ping(icon);
        icon[0] = 9;
        ping.iconPng()[0] = 9;
        assertThat(ping.iconPng()).containsExactly(1, 2);
        byte[] written = {4};
        ping.iconPng(written);
        written[0] = 9;
        assertThat(ping.iconPng()).containsExactly(4);
        ping.iconPng(null);
        assertThat(ping.iconPng()).isNull();
        assertThatThrownBy(() -> ping.sample().clear())
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void thePingHookNeverFiresUnlessThePlatformOffersIt() {
        ServerInfoBridge info =
                (ServerInfoBridge)
                        Proxy.newProxyInstance(
                                ServerInfoBridge.class.getClassLoader(),
                                new Class<?>[] {ServerInfoBridge.class},
                                (proxy, method, args) ->
                                        InvocationHandler.invokeDefault(proxy, method, args));
        assertThat(info.ping()).isSameAs(HookPoint.none());
    }
}
