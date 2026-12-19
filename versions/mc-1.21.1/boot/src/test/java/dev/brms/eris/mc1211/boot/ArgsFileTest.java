// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.boot;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import dev.brms.eris.mc1211.boot.ArgsFile.ModuleDirective;
import java.util.List;
import org.junit.jupiter.api.Test;

class ArgsFileTest {

    private static final String UNIX =
            """
            -p libraries/a/a.jar:libraries/b/b.jar
            --add-modules ALL-MODULE-PATH
            --add-opens java.base/java.util.jar=cpw.mods.securejarhandler
            --add-exports jdk.naming.dns/com.sun.jndi.dns=java.naming,other
            -Djava.net.preferIPv6Addresses=system
            -DlegacyClassPath=libraries/x.jar:libraries/y.jar
            cpw.mods.bootstraplauncher.BootstrapLauncher
            --launchTarget forgeserver
            --fml.mcVersion 1.21.1
            """;

    @Test
    void parsesUnixFormat() {
        ArgsFile args = ArgsFile.parse(UNIX, ":");

        assertThat(args.modulePath()).containsExactly("libraries/a/a.jar", "libraries/b/b.jar");
        assertThat(args.addModules()).containsExactly("ALL-MODULE-PATH");
        assertThat(args.addOpens())
                .containsExactly(
                        new ModuleDirective(
                                "java.base",
                                "java.util.jar",
                                List.of("cpw.mods.securejarhandler")));
        assertThat(args.addExports())
                .containsExactly(
                        new ModuleDirective(
                                "jdk.naming.dns",
                                "com.sun.jndi.dns",
                                List.of("java.naming", "other")));
        assertThat(args.systemProperties())
                .containsEntry("java.net.preferIPv6Addresses", "system")
                .containsEntry("legacyClassPath", "libraries/x.jar:libraries/y.jar");
        assertThat(args.mainClass()).isEqualTo("cpw.mods.bootstraplauncher.BootstrapLauncher");
        assertThat(args.programArguments())
                .containsExactly("--launchTarget", "forgeserver", "--fml.mcVersion", "1.21.1");
        assertThat(args.unrecognised()).isEmpty();
    }

    @Test
    void parsesWindowsFormatWithSemicolons() {
        String text = "-p libraries/a.jar;libraries/b.jar\r\nMain\r\n--x y\r\n";

        ArgsFile args = ArgsFile.parse(text, ";");

        assertThat(args.modulePath()).containsExactly("libraries/a.jar", "libraries/b.jar");
        assertThat(args.mainClass()).isEqualTo("Main");
        assertThat(args.programArguments()).containsExactly("--x", "y");
    }

    @Test
    void supportsEqualsFormQuotesAndComments() {
        String text =
                """
                # a comment
                --module-path="dir with space/a.jar":b.jar
                --add-opens=m/p=n
                -Dname="two words" -Dflag
                -Xmx1G
                Main "quoted arg" 'single \\' quote'
                """;

        ArgsFile args = ArgsFile.parse(text, ":");

        assertThat(args.modulePath()).containsExactly("dir with space/a.jar", "b.jar");
        assertThat(args.addOpens()).containsExactly(new ModuleDirective("m", "p", List.of("n")));
        assertThat(args.systemProperties())
                .containsEntry("name", "two words")
                .containsEntry("flag", "");
        assertThat(args.unrecognised()).containsExactly("-Xmx1G");
        assertThat(args.programArguments()).containsExactly("quoted arg", "single ' quote");
    }

    @Test
    void rejectsMissingMainClassAndBadDirectives() {
        assertThatThrownBy(() -> ArgsFile.parse("-p a.jar", ":"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ArgsFile.parse("--add-opens nonsense Main", ":"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ArgsFile.parse("Main \"unterminated", ":"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
