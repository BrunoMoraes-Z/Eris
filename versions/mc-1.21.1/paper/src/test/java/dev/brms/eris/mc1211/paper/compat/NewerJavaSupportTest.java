// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.paper.compat;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class NewerJavaSupportTest {

    private final System.Logger logger = System.getLogger("test");
    private String previous;

    @BeforeEach
    void clear() {
        previous = System.clearProperty(NewerJavaSupport.PROPERTY);
    }

    @AfterEach
    void restore() {
        System.clearProperty(NewerJavaSupport.PROPERTY);
        if (previous != null) {
            System.setProperty(NewerJavaSupport.PROPERTY, previous);
        }
    }

    @Test
    void setsThePropertyOnlyForProtocolLibOnANewerJava() {
        NewerJavaSupport.prepare(true, 21, logger);
        NewerJavaSupport.prepare(false, 25, logger);
        assertThat(System.getProperty(NewerJavaSupport.PROPERTY)).isNull();

        NewerJavaSupport.prepare(true, 25, logger);
        assertThat(System.getProperty(NewerJavaSupport.PROPERTY)).isEqualTo("true");
    }

    @Test
    void keepsTheOwnersValue() {
        System.setProperty(NewerJavaSupport.PROPERTY, "false");
        NewerJavaSupport.prepare(true, 25, logger);
        assertThat(System.getProperty(NewerJavaSupport.PROPERTY)).isEqualTo("false");
    }
}
