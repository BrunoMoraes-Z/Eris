// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.bridge.KickCause;
import dev.brms.eris.bridge.LoginResult;
import dev.brms.eris.bridge.PlayerKick;
import dev.brms.eris.bridge.PlayerLogin;
import dev.brms.eris.bridge.PlayerPreLogin;
import dev.brms.eris.bridge.ProfileData;
import java.net.InetAddress;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.api.io.TempDir;

/**
 * The pre-login, login and kick hooks through the binding and the {@code login} fixture plugin: the
 * events fire on the right thread, plugin decisions flow back into the hook objects, and a decision
 * a plugin did not take leaves the game's own values untouched.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LoginEventsTest {

    private final FakeBridge bridge = new FakeBridge();
    private PaperBinding binding;

    @BeforeAll
    void start(@TempDir Path tmp) throws Exception {
        Path plugins = tmp.resolve("plugins");
        Files.createDirectories(plugins);
        Files.copy(
                PaperBindingEndToEndTest.fixtureJar("login"),
                plugins.resolve("login.jar"),
                StandardCopyOption.REPLACE_EXISTING);
        binding =
                new PaperBinding(
                        bridge,
                        getClass().getClassLoader(),
                        plugins,
                        System.getLogger("eris-test"));
        binding.start();
    }

    @AfterAll
    void stop() {
        binding.close();
    }

    private PlayerPreLogin preLoginOffThread(String name) throws Exception {
        PlayerPreLogin event =
                new PlayerPreLogin(
                        name,
                        UUID.nameUUIDFromBytes(name.getBytes()),
                        InetAddress.getLoopbackAddress(),
                        false,
                        "",
                        new ProfileData(UUID.nameUUIDFromBytes(name.getBytes()), name, List.of()));
        CompletableFuture.runAsync(() -> bridge.preLogin.fire(event)).get();
        return event;
    }

    private boolean said(String fragment) {
        return bridge.console.messages.stream().anyMatch(m -> m.contains(fragment));
    }

    @Test
    void preLoginFiresOffTheMainThreadAndAPluginCanRefuse() throws Exception {
        PlayerPreLogin ok = preLoginOffThread("Alice");
        assertThat(ok.result()).isEqualTo(LoginResult.ALLOWED);
        assertThat(said("login: pre Alice main=false result=ALLOWED addr=true uuid=true")).isTrue();

        PlayerPreLogin denied = preLoginOffThread("DenyBob");
        assertThat(denied.result()).isEqualTo(LoginResult.KICK_OTHER);
        assertThat(denied.messageJson()).contains("denied at pre-login");
    }

    @Test
    void aPluginThatReplacesTheProfileChangesTheLoginProfile() throws Exception {
        PlayerPreLogin event = preLoginOffThread("SkinSue");
        assertThat(event.result()).isEqualTo(LoginResult.ALLOWED);
        assertThat(event.profile().name()).isEqualTo("SkinSue");
        assertThat(event.profile().properties())
                .extracting(p -> p.name() + "=" + p.value())
                .containsExactly("textures=skin-value");
    }

    @Test
    void loginFiresOnTheMainThreadWithTheGameVerdictAndAPluginCanOverrideIt() {
        FakeBridge.FakePlayer vip = new FakeBridge.FakePlayer("VipCarol");
        String full = "{\"translate\":\"multiplayer.disconnect.server_full\"}";
        PlayerLogin allowed =
                new PlayerLogin(
                        vip, InetAddress.getLoopbackAddress(), "", LoginResult.KICK_FULL, full);
        bridge.login.fire(allowed);
        assertThat(said("login: login VipCarol main=true result=KICK_FULL")).isTrue();
        assertThat(allowed.result()).isEqualTo(LoginResult.ALLOWED);

        FakeBridge.FakePlayer regular = new FakeBridge.FakePlayer("Dave");
        PlayerLogin refused =
                new PlayerLogin(
                        regular, InetAddress.getLoopbackAddress(), "", LoginResult.KICK_FULL, full);
        bridge.login.fire(refused);
        assertThat(refused.result()).isEqualTo(LoginResult.KICK_FULL);
        // Untouched: the game's own component, not a re-serialised copy, goes back.
        assertThat(refused.messageJson()).isEqualTo(full);

        FakeBridge.FakePlayer late = new FakeBridge.FakePlayer("LateEve");
        PlayerLogin lateRefusal =
                new PlayerLogin(
                        late, InetAddress.getLoopbackAddress(), "", LoginResult.ALLOWED, "");
        bridge.login.fire(lateRefusal);
        assertThat(lateRefusal.result()).isEqualTo(LoginResult.KICK_OTHER);
        assertThat(lateRefusal.messageJson()).contains("late refusal");
    }

    @Test
    void kickCanBeCancelledAndItsMessagesChanged() {
        String reason = "{\"translate\":\"multiplayer.disconnect.kicked\"}";
        String leave = "{\"translate\":\"multiplayer.player.left\",\"with\":[\"X\"]}";

        PlayerKick stay =
                new PlayerKick(
                        new FakeBridge.FakePlayer("StayFay"),
                        KickCause.KICK_COMMAND,
                        reason,
                        leave);
        bridge.kick.fire(stay);
        assertThat(stay.cancelled()).isTrue();
        assertThat(said("login: kick StayFay main=true cause=KICK_COMMAND")).isTrue();

        PlayerKick msg =
                new PlayerKick(
                        new FakeBridge.FakePlayer("MsgGus"), KickCause.IDLING, reason, leave);
        bridge.kick.fire(msg);
        assertThat(msg.cancelled()).isFalse();
        assertThat(msg.reasonJson()).contains("custom reason");
        assertThat(msg.leaveMessageJson()).contains("bye MsgGus");

        PlayerKick plain =
                new PlayerKick(new FakeBridge.FakePlayer("Hal"), KickCause.TIMEOUT, reason, leave);
        bridge.kick.fire(plain);
        assertThat(plain.reasonJson()).isEqualTo(reason);
        assertThat(plain.leaveMessageJson()).isEqualTo(leave);
    }

    @Test
    void everyKickCauseNameIsAPaperCauseOrUnknown() {
        java.util.Set<String> paper =
                java.util.Arrays.stream(org.bukkit.event.player.PlayerKickEvent.Cause.values())
                        .map(Enum::name)
                        .collect(java.util.stream.Collectors.toSet());
        for (KickCause cause : KickCause.values()) {
            assertThat(cause == KickCause.UNKNOWN || paper.contains(cause.name()))
                    .as(cause.name())
                    .isTrue();
        }
    }

    @Test
    void aDuplicateLoginKickIsNeverReportedCancelled() {
        // StayAmy's name would cancel; a duplicate-login kick ignores it.
        PlayerKick kick =
                new PlayerKick(
                        new FakeBridge.FakePlayer("StayDup"),
                        KickCause.DUPLICATE_LOGIN,
                        "{\"translate\":\"multiplayer.disconnect.duplicate_login\"}",
                        "{\"text\":\"x\"}");
        bridge.kick.fire(kick);
        assertThat(kick.cancelled()).isFalse();
    }
}
