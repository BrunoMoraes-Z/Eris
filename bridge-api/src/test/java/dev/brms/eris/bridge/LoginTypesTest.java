// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

import java.net.InetAddress;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** Defaults, null rejection and the cancel rule of the login and kick payloads. */
class LoginTypesTest {

    private static final UUID ID = UUID.nameUUIDFromBytes("x".getBytes());
    private static final ProfileData PROFILE = new ProfileData(ID, "X", List.of());

    private static PlayerPreLogin pre() {
        return new PlayerPreLogin("X", ID, InetAddress.getLoopbackAddress(), false, "", PROFILE);
    }

    private static PlayerBridge player() {
        return (PlayerBridge)
                java.lang.reflect.Proxy.newProxyInstance(
                        PlayerBridge.class.getClassLoader(),
                        new Class<?>[] {PlayerBridge.class},
                        (proxy, method, args) -> null);
    }

    @Test
    void preLoginStartsAllowedWithNoMessage() {
        PlayerPreLogin event = pre();
        assertThat(event.result()).isEqualTo(LoginResult.ALLOWED);
        assertThat(event.messageJson()).isEmpty();
        assertThat(event.profile()).isEqualTo(PROFILE);
        event.result(LoginResult.KICK_FULL);
        assertThat(event.result()).isEqualTo(LoginResult.KICK_FULL);
    }

    @Test
    void preLoginRejectsNulls() {
        PlayerPreLogin event = pre();
        assertThatNullPointerException().isThrownBy(() -> event.result(null));
        assertThatNullPointerException().isThrownBy(() -> event.messageJson(null));
        assertThatNullPointerException().isThrownBy(() -> event.profile(null));
        assertThatNullPointerException()
                .isThrownBy(() -> new PlayerPreLogin(null, ID, null, false, "", PROFILE));
        assertThatNullPointerException()
                .isThrownBy(() -> new PlayerPreLogin("X", ID, null, false, null, PROFILE));
    }

    @Test
    void loginStartsWithTheGamesVerdict() {
        PlayerLogin event =
                new PlayerLogin(player(), null, "", LoginResult.KICK_WHITELIST, "{\"a\":1}");
        assertThat(event.result())
                .isEqualTo(event.gameResult())
                .isEqualTo(LoginResult.KICK_WHITELIST);
        assertThat(event.messageJson()).isEqualTo(event.gameMessageJson()).isEqualTo("{\"a\":1}");
        event.result(LoginResult.ALLOWED);
        assertThat(event.gameResult()).isEqualTo(LoginResult.KICK_WHITELIST);
    }

    @Test
    void loginRejectsNulls() {
        PlayerLogin event = new PlayerLogin(player(), null, "", LoginResult.ALLOWED, "");
        assertThatNullPointerException().isThrownBy(() -> event.result(null));
        assertThatNullPointerException().isThrownBy(() -> event.messageJson(null));
        assertThatNullPointerException()
                .isThrownBy(() -> new PlayerLogin(null, null, "", LoginResult.ALLOWED, ""));
        assertThatNullPointerException()
                .isThrownBy(() -> new PlayerLogin(player(), null, "", null, ""));
    }

    @Test
    void kickIsCancellableExceptForADuplicateLogin() {
        PlayerKick normal = new PlayerKick(player(), KickCause.IDLING, "r", "l");
        assertThat(normal.cancellable()).isTrue();
        normal.cancelled(true);
        assertThat(normal.cancelled()).isTrue();

        PlayerKick duplicate = new PlayerKick(player(), KickCause.DUPLICATE_LOGIN, "r", "l");
        assertThat(duplicate.cancellable()).isFalse();
        duplicate.cancelled(true);
        assertThat(duplicate.cancelled()).isFalse();
    }

    @Test
    void kickRejectsNulls() {
        PlayerKick event = new PlayerKick(player(), KickCause.UNKNOWN, "r", "l");
        assertThatNullPointerException().isThrownBy(() -> event.reasonJson(null));
        assertThatNullPointerException().isThrownBy(() -> event.leaveMessageJson(null));
        assertThatNullPointerException().isThrownBy(() -> new PlayerKick(player(), null, "r", "l"));
    }
}
