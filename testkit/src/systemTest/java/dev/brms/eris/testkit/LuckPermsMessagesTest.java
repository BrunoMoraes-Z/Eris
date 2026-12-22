// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * What the real LuckPerms 5.5.96 says to players, on Paper build 133 and on Eris. LuckPerms renders
 * every message to a player in the player's language ({@code Player#locale()}), and after a change
 * it notifies the online staff before it saves: an exception while it does loses the change. So an
 * operator stays online while the console makes a batch of changes, the changes are read back after
 * a server restart, {@code /lp} is typed by an operator and by a non-operator who holds the
 * permission, and the replies must reach the client.
 */
class LuckPermsMessagesTest {

    private static final String STAFF = LuckPermsDifferentialTest.BOT;
    private static final String GUEST = "ErisGuest";
    private static final int BATCH = 4;

    /**
     * The client's chat text keeps only part of a component ({@link NbtText} skips the plain
     * strings of a list), the same way on both servers, so the expected substrings are the parts it
     * keeps: the node and the value of a "Set ... to ..." reply, the user name of an info reply.
     */
    private static FixtureScript script() {
        FixtureScript.Builder script =
                LuckPermsDifferentialTest.base("luckperms-messages")
                        .file("plugins/LpDrive/mode.txt", "locale")
                        .awaitConsole("luckperms enabled", "Successfully enabled\\.")
                        .awaitConsole("drive enabled", "lpdrive: enabled")
                        .hold(STAFF)
                        // After the join: for an offline name NeoForge, like vanilla, asks Mojang
                        // and ops that account's UUID, which Paper does not do in offline mode.
                        .console("op " + STAFF, "Made " + STAFF + " a server operator")
                        .awaitConsole("initial locale", "lpdrive: locale=en_US raw=en_us");
        for (int i = 1; i <= BATCH; i++) {
            script.console(
                    "lp user " + STAFF + " permission set lp.batch." + i + " true",
                    "Set lp\\.batch\\." + i + " to true");
        }
        script.type(STAFF, "lp user " + STAFF + " permission set lp.typed true", "lp.typedtrue")
                .language(STAFF, "pt_br")
                .awaitConsole("changed locale", "lpdrive: locale=pt_BR raw=pt_br")
                // LuckPerms drops a command typed while the previous one is still finishing.
                .client(
                        "settle",
                        port -> {
                            Thread.sleep(3_000);
                            return java.util.List.of("3 s");
                        })
                .type(
                        STAFF,
                        "lp user " + STAFF + " permission set lp.translated true",
                        "lp.translated")
                .language(STAFF, "x_y_z_w")
                .awaitConsole("odd locale", "lpdrive: locale=x_Y_z_w raw=x_y_z_w")
                .console(
                        "lp group default permission set luckperms.user.info true",
                        "Set luckperms\\.user\\.info to true")
                .hold(GUEST)
                .type(GUEST, "lp user " + GUEST + " info", "erisguest")
                .restart();
        for (int i = 1; i <= BATCH; i++) {
            script.console(check("lp.batch." + i), answer("lp.batch." + i));
        }
        return script.console(check("lp.typed"), answer("lp.typed"))
                .console(check("lp.translated"), answer("lp.translated"))
                .stop()
                .build();
    }

    private static String check(String node) {
        return "lp user " + STAFF + " permission check " + node;
    }

    private static String answer(String node) {
        return "(has "
                + node.replace(".", "\\.")
                + " set to \\w+|does not have "
                + node.replace(".", "\\.")
                + ")";
    }

    @Test
    void repliesReachThePlayerAndEveryChangeSurvivesARestart() throws Exception {
        Result result = DifferentialRun.both(script());
        System.out.println(result.markdown());
        LuckPermsDifferentialTest.keepLibraries("diff-luckperms-messages-paper");

        result.requireMatch();
        // Every change was read back after the restart, on Eris as well as on Paper.
        assertThat(result.eris().observations())
                .filteredOn(o -> o.description().contains("permission check"))
                .hasSize(BATCH + 2)
                .allMatch(o -> o.description().endsWith("set to true"));
        LuckPermsDifferentialTest.assertQuietLog("diff-luckperms-messages-eris");
    }
}
