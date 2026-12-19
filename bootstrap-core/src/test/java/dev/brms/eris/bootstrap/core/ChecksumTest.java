// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bootstrap.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class ChecksumTest {

    @Test
    void hexIsNormalisedToLowerCase() {
        assertThat(Checksum.sha1("A".repeat(40)).hex()).isEqualTo("a".repeat(40));
    }

    @Test
    void wrongLengthOrNonHexIsRejected() {
        assertThatThrownBy(() -> Checksum.sha1("abc")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Checksum.sha256("g".repeat(64)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Checksum.sha256("a".repeat(40)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void prefixesWhitespaceAndOtherAlgorithmLengthsAreRejected() {
        for (String bad :
                new String[] {"0x" + "a".repeat(38), " " + "a".repeat(39), "a".repeat(41), ""}) {
            assertThatThrownBy(() -> Checksum.sha1(bad))
                    .as(bad)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> Checksum.sha256("a".repeat(63) + "\n"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pinnedComponentRejectsPathsThatEscapeTheServerDirectory() {
        for (String bad : new String[] {"../x", "/abs", "a/../b", "a\\b", "C:/x", "a//b", ""}) {
            assertThatThrownBy(() ->
                            new PinnedComponent(
                                    "id",
                                    java.net.URI.create("https://h/x"),
                                    1,
                                    Checksum.sha1(Fixtures.SHA1_A),
                                    bad))
                    .as(bad)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
