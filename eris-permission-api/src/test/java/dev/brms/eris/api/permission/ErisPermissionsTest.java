// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.api.permission;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition;
import dev.brms.eris.bridge.PermissionProvider;
import dev.brms.eris.bridge.Subscription;
import dev.brms.eris.bridge.Tri;
import org.junit.jupiter.api.Test;

class ErisPermissionsTest {

    @Test
    void providersAreOrderedAndRemovedBySubscription() {
        ErisPermissions registry = ErisPermissions.get();
        PermissionProvider first = (s, n) -> Tri.TRUE;
        PermissionProvider second = (s, n) -> Tri.FALSE;
        Subscription a = registry.addProvider(first);
        Subscription b = registry.addProvider(second);
        try {
            assertThat(registry.providers()).containsExactly(first, second);
            a.close();
            a.close(); // idempotent
            assertThat(registry.providers()).containsExactly(second);
        } finally {
            a.close();
            b.close();
        }
        assertThat(registry.providers()).isEmpty();
    }

    @Test
    void invalidateReachesListenersAndSurvivesABrokenOne() {
        java.util.List<java.util.UUID> seen = new java.util.ArrayList<>();
        Subscription broken =
                ErisPermissions.get()
                        .addInvalidationListener(id -> {
                            throw new IllegalStateException("boom");
                        });
        Subscription good = ErisPermissions.get().addInvalidationListener(seen::add);
        java.util.UUID subject = java.util.UUID.randomUUID();
        try {
            ErisPermissions.get().invalidate(subject);
            assertThat(seen).containsExactly(subject);
            good.close();
            ErisPermissions.get().invalidate(subject);
            assertThat(seen).hasSize(1);
        } finally {
            broken.close();
            good.close();
        }
    }

    @Test
    void snapshotsAreImmutable() {
        Subscription s = ErisPermissions.get().addProvider((u, n) -> Tri.UNDEFINED);
        try {
            assertThatThrownBy(() -> ErisPermissions.get().providers().clear())
                    .isInstanceOf(UnsupportedOperationException.class);
        } finally {
            s.close();
        }
    }

    @Test
    void nullProviderIsRejected() {
        assertThatThrownBy(() -> ErisPermissions.get().addProvider(null))
                .isInstanceOf(NullPointerException.class);
    }

    /** The public API depends on the JDK and bridge-api only. */
    @Test
    void apiPackageDependsOnlyOnJdkAndBridgeTypes() {
        var classes =
                new ClassFileImporter()
                        .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
                        .importPackages("dev.brms.eris.api.permission");
        ArchRuleDefinition.classes()
                .should()
                .onlyDependOnClassesThat()
                .resideInAnyPackage(
                        "java..", "dev.brms.eris.api.permission..", "dev.brms.eris.bridge..")
                .check(classes);
    }
}
