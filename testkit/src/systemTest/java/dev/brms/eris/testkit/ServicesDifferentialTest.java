// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import static org.assertj.core.api.Assertions.assertThat;

import dev.brms.eris.testkit.DifferentialRun.Result;
import org.junit.jupiter.api.Test;

/**
 * Milestone M1 acceptance (docs/PLUGIN-ROADMAP.md section 2): the real Vault and PlaceholderAPI
 * jars, plus the {@code services} fixture (an economy provider and a PlaceholderAPI expansion), run
 * the same script on the pinned Paper reference and on Eris, and every observation must be
 * identical. A difference is a finding about Eris (or about the fixture), never normalised away.
 */
class ServicesDifferentialTest {

    static final FixtureScript SERVICES =
            FixtureScript.named("services")
                    .plugin(TestEnvironment.vaultPlugin())
                    .plugin(TestEnvironment.placeholderApiPlugin())
                    .plugin(TestEnvironment.servicesFixturePlugin())
                    // No update checks and no eCloud access: the run must not depend on the
                    // network.
                    .file("plugins/Vault/config.yml", "update-check: false\n")
                    // bStats would start a non-daemon thread that keeps a stopping Eris alive
                    // (see the report: Paper ends the JVM itself, Eris does not yet).
                    .file(
                            "plugins/bStats/config.yml",
                            "enabled: false\nserverUuid: 00000000-0000-0000-0000-000000000000\nlogFailedRequests: false\n")
                    .file(
                            "plugins/PlaceholderAPI/config.yml",
                            "check_updates: false\ncloud_enabled: false\n")
                    .awaitConsole("vault enabled", "\\[Vault\\] Enabled Version \\S+")
                    .awaitConsole("fixture enabled", "svc: enabled expansion=\\w+")
                    // PlaceholderAPI registers its expansions when ServerLoadEvent fires.
                    .awaitConsole(
                            "placeholder expansions initialised",
                            "\\[PlaceholderAPI\\] Placeholder expansion registration initializing\\.\\.\\.")
                    .console("vault-info", "Vault v\\S+ Information")
                    .awaitConsole("vault economy", "\\[Vault\\] Economy: .*")
                    .awaitConsole("vault permission", "\\[Vault\\] Permission: .*")
                    .awaitConsole("vault chat", "\\[Vault\\] Chat: .*")
                    .join("ErisBot", "ErisServices says hi ErisBot")
                    .awaitConsole(
                            "join permissions",
                            "svc: join ErisBot use=\\w+ admin=\\w+ none=\\w+ unknown=\\w+ set=\\w+ op=\\w+")
                    .awaitConsole(
                            "join vault permission",
                            "svc: join vault-perm ErisBot use=\\w+ admin=\\w+")
                    .awaitConsole("join placeholders", "svc: join papi .*")
                    .console("papi parse ErisBot %erisfx_motd%", "A Minecraft Server")
                    .console("svcdump", "svc: end")
                    .awaitConsole("economy", "svc: economy=.*")
                    .awaitConsole("offline player", "svc: offline ErisBot .*")
                    .awaitConsole("economy flow", "svc: economy-flow .*")
                    .awaitConsole("permission service", "svc: permission=.*")
                    .awaitConsole("chat service", "svc: chat=.*")
                    .awaitConsole("known services", "svc: services=.*")
                    .awaitConsole("placeholders", "svc: papi \\S.*")
                    .awaitConsole("expansion registered", "svc: papi-registered=\\w+")
                    .awaitConsole("server facts", "svc: server \\d+ \\d+")
                    // Operator, whitelist and ban state seen through OfflinePlayer and the bridge.
                    .console("op ErisBot", "Made ErisBot a server operator")
                    .join("ErisBot", "ErisServices says hi ErisBot")
                    .awaitConsole(
                            "operator permissions",
                            "svc: join ErisBot use=true admin=true none=false unknown=true set=true op=true")
                    .awaitConsole(
                            "operator vault permission",
                            "svc: join vault-perm ErisBot use=true admin=true")
                    .console("whitelist add ErisBot", "Added ErisBot to the whitelist")
                    .console("ban ErisBot", "Banned ErisBot")
                    .console("svcdump", "svc: end")
                    .awaitConsole(
                            "offline player flags",
                            "svc: offline ErisBot uuid=\\S+ name=ErisBot online=false op=true banned=true whitelisted=true")
                    .stop()
                    .build();

    @Test
    void vaultAndPlaceholderApiBehaveTheSameOnPaperAndOnEris() throws Exception {
        Result result = DifferentialRun.both(SERVICES);
        System.out.println(result.markdown());

        result.requireMatch();
        assertThat(QuietLog.ofErisRun(SERVICES.name())).as("quiet Eris log").isEmpty();
        assertThat(result.reference().exitCode()).as("Paper exit code").isZero();
        assertThat(result.eris().exitCode()).as("Eris exit code").isZero();
    }
}
