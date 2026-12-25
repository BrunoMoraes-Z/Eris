// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

/** What the real plugins of the differentials are known to log as problems on Eris. */
final class KnownLogs {

    static final QuietLog.Expected ESSENTIALS_SERVER_NOTICE =
            QuietLog.Expected.line(
                    "EssentialsX logs this at ERROR once on a server it does not recognise (Paper"
                            + " gets its 'unsupported server version' ERROR the same way)",
                    1,
                    "ERROR.*\\[Essentials] You are running a server that does not properly support"
                            + " Bukkit plugins");

    /**
     * EssentialsX asks GitHub for updates in an async task. When the server stops before the answer
     * arrives, the plugin's class loader is closed under the task, on Paper as on Eris. It depends
     * on the network and on timing.
     */
    static final QuietLog.Expected ESSENTIALS_UPDATE_CHECK =
            QuietLog.Expected.thrown(
                            "EssentialsX's update check outliving the plugin",
                            0,
                            1,
                            "Plugin Essentials threw while handling task",
                            "NoClassDefFoundError: com/earth2me/essentials/updatecheck/")
                    .causedBy(
                            "ClassNotFoundException: com\\.earth2me\\.essentials\\.updatecheck\\.");

    /**
     * The same update check still waiting for GitHub when the server's five seconds for async tasks
     * are over: the server names the plugin, as Paper does. It depends on the network.
     */
    static final QuietLog.Expected ESSENTIALS_SLOW_UPDATE_CHECK =
            new QuietLog.Expected(
                    "EssentialsX's update check still running after the shutdown wait",
                    java.util.regex.Pattern.compile("ERROR.*Nag author\\(s\\).* of 'Essentials v"),
                    null,
                    0,
                    1,
                    java.util.List.of());

    private KnownLogs() {}

    /** The three records above for a run that started EssentialsX {@code boots} times. */
    static java.util.List<QuietLog.Expected> essentials(int boots) {
        return java.util.stream.Stream.of(
                        ESSENTIALS_SERVER_NOTICE,
                        ESSENTIALS_UPDATE_CHECK,
                        ESSENTIALS_SLOW_UPDATE_CHECK)
                .map(one ->
                        new QuietLog.Expected(
                                one.why(),
                                one.header(),
                                one.thrown(),
                                one.min() * boots,
                                one.max() * boots,
                                one.causes()))
                .toList();
    }
}
