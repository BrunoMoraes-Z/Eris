// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import static org.assertj.core.api.Assertions.assertThat;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.Connection;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.contents.TranslatableContents;
import net.minecraft.network.protocol.PacketFlow;
import org.junit.jupiter.api.Test;

/** The pre-login pool: a failing continuation ends the login, closing never loses a login. */
class LoginPoolTest {

    private static Connection connection() {
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        return connection;
    }

    private static GameProfile profile(String name) {
        return new GameProfile(UUID.nameUUIDFromBytes(name.getBytes()), name);
    }

    private static String key(Component component) {
        return component.getContents() instanceof TranslatableContents t ? t.getKey() : "?";
    }

    @Test
    void aContinuationThatThrowsEndsTheLoginWithAGenericMessage() throws Exception {
        ErisHooks hooks = new ErisHooks(null, System.getLogger("eris-test"));
        try {
            hooks.preLoginHook().subscribe(event -> {});
            List<String> refused = new CopyOnWriteArrayList<>();
            CountDownLatch done = new CountDownLatch(1);
            boolean async =
                    LoginFlow.preLogin(
                            connection(),
                            profile("Thrower"),
                            false,
                            use -> {
                                throw new IllegalStateException("the game refused to continue");
                            },
                            reason -> {
                                refused.add(key(reason));
                                done.countDown();
                            });
            assertThat(async).isTrue();
            assertThat(done.await(10, TimeUnit.SECONDS)).isTrue();
            assertThat(refused).containsExactly("multiplayer.disconnect.generic");
        } finally {
            hooks.close();
        }
    }

    @Test
    void closingWithLoginsPendingDisconnectsEachOfThemAndLosesNone() throws Exception {
        ErisHooks hooks = new ErisHooks(null, System.getLogger("eris-test"));
        CountDownLatch release = new CountDownLatch(1);
        CountDownLatch busy = new CountDownLatch(8);
        hooks.preLoginHook()
                .subscribe(event -> {
                    busy.countDown();
                    try {
                        release.await();
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
        List<String> proceeded = new CopyOnWriteArrayList<>();
        List<String> refused = new CopyOnWriteArrayList<>();
        int logins = 11;
        for (int i = 0; i < logins; i++) {
            String name = "Pending" + i;
            assertThat(
                            LoginFlow.preLogin(
                                    connection(),
                                    profile(name),
                                    false,
                                    use -> proceeded.add(name),
                                    reason -> refused.add(key(reason))))
                    .isTrue();
        }
        // Eight logins hold the eight pool threads; three wait in the queue.
        assertThat(busy.await(10, TimeUnit.SECONDS)).isTrue();
        hooks.close();
        release.countDown();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
        while (proceeded.size() + refused.size() < logins && System.nanoTime() < deadline) {
            Thread.sleep(20);
        }
        assertThat(proceeded.size() + refused.size())
                .as("every login got an answer")
                .isEqualTo(logins);
        assertThat(refused).containsOnly("multiplayer.disconnect.server_shutdown").hasSize(3);
    }
}
