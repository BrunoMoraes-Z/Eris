// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The payloads and default hook points of the projectile contracts (ADR-065). */
class ProjectilePayloadsTest {

    private static <T> T fake(Class<T> type) {
        return type.cast(
                java.lang.reflect.Proxy.newProxyInstance(
                        type.getClassLoader(),
                        new Class<?>[] {type},
                        (proxy, method, args) -> null));
    }

    @Test
    void anImpactIsAnEntityOrABlockWithItsFace() {
        BlockRef block = new BlockRef("minecraft:overworld", new BlockCoord(0, 64, 0));
        assertThat(ProjectileImpact.onBlock(block, BlockSide.UP).entity()).isEmpty();
        assertThat(ProjectileImpact.onEntity(fake(EntityBridge.class)).face()).isEmpty();
        assertThatThrownBy(() ->
                        new ProjectileImpact(
                                Optional.empty(), Optional.of(block), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() ->
                        new ProjectileImpact(Optional.empty(), Optional.empty(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void aSplashIsEditedOnlyByANewList() {
        PotionSplash.Affected one = new PotionSplash.Affected(fake(LivingEntityBridge.class), 0.5);
        PotionSplash splash =
                new PotionSplash(
                        fake(EntityBridge.class),
                        ProjectileImpact.onEntity(fake(EntityBridge.class)),
                        List.of(one));
        assertThat(splash.edited()).isFalse();
        splash.affected(List.of());
        assertThat(splash.edited()).isTrue();
        assertThat(splash.affected()).isEmpty();
    }

    @Test
    void anIntensityIsAShare() {
        LivingEntityBridge entity = fake(LivingEntityBridge.class);
        for (double wrong : new double[] {-0.1, 1.1, Double.NaN}) {
            assertThatThrownBy(() -> new PotionSplash.Affected(entity, wrong))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void aCloudWithoutEffectsNeedsPermission() {
        LingeringSplash splash =
                new LingeringSplash(
                        fake(EntityBridge.class),
                        ProjectileImpact.onEntity(fake(EntityBridge.class)),
                        fake(EntityBridge.class));
        assertThat(splash.allowEmptyCloud()).isFalse();
        assertThat(splash.cancelled()).isFalse();
    }

    @Test
    void theDefaultsNeverFire() {
        ProjectileHooks hooks = ProjectileHooks.none();
        assertThat(
                        List.of(
                                hooks.hit(),
                                hooks.shootBow(),
                                hooks.potionSplash(),
                                hooks.lingeringSplash()))
                .noneMatch(HookPoint::hasSubscribers);
    }
}
