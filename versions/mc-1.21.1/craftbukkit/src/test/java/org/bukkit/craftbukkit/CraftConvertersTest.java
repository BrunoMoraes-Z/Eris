// SPDX-License-Identifier: GPL-3.0-only

package org.bukkit.craftbukkit;

import static org.assertj.core.api.Assertions.assertThat;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import net.minecraft.SharedConstants;
import net.minecraft.core.Holder;
import net.minecraft.core.particles.DustColorTransitionOptions;
import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.core.particles.ParticleOptions;
import net.minecraft.core.particles.ParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.Bootstrap;
import net.minecraft.sounds.SoundEvent;
import net.neoforged.fml.loading.LoadingModList;
import org.bukkit.Color;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.craftbukkit.inventory.CraftMerchantRecipe;
import org.bukkit.craftbukkit.potion.CraftPotionEffectType;
import org.bukkit.inventory.MerchantRecipe;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * The converter classes ProtocolLib looks up by shape: their declared static methods are those of
 * Paper build 133 ({@code javap}), and what needs no server is checked here. The rest is compared
 * with Paper by {@code ProtocolLibConvertersDifferentialTest}.
 */
class CraftConvertersTest {

    @BeforeAll
    static void bootstrap() {
        SharedConstants.tryDetectVersion();
        LoadingModList.of(List.of(), List.of(), List.of(), List.of(), Map.of());
        Bootstrap.bootStrap();
    }

    private static List<String> statics(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(m -> Modifier.isPublic(m.getModifiers()))
                .filter(m -> Modifier.isStatic(m.getModifiers()))
                .map(CraftConvertersTest::shape)
                .sorted()
                .toList();
    }

    private static String shape(Method method) {
        return method.getReturnType().getSimpleName()
                + " "
                + method.getName()
                + "("
                + String.join(
                        ",",
                        Arrays.stream(method.getParameterTypes())
                                .map(Class::getSimpleName)
                                .toList())
                + ")";
    }

    @Test
    void theDeclaredStaticsArePapers() {
        assertThat(statics(CraftParticle.class))
                .containsExactly(
                        "Object convertLegacy(Object)",
                        "Particle minecraftToBukkit(ParticleType)",
                        "ParticleOptions createParticleParam(Particle,Object)",
                        "ParticleType bukkitToMinecraft(Particle)");
        assertThat(statics(CraftSound.class))
                .containsExactly(
                        "Holder bukkitToMinecraftHolder(Sound)",
                        "Sound minecraftToBukkit(SoundEvent)",
                        "SoundEvent bukkitToMinecraft(Sound)",
                        "String getSound(Sound)");
        assertThat(statics(CraftPotionEffectType.class))
                .containsExactly(
                        "Holder bukkitToMinecraftHolder(PotionEffectType)",
                        "MobEffect bukkitToMinecraft(PotionEffectType)",
                        "PotionEffectType minecraftHolderToBukkit(Holder)",
                        "PotionEffectType minecraftToBukkit(MobEffect)");
        assertThat(statics(CraftMerchantRecipe.class))
                .containsExactly("CraftMerchantRecipe fromBukkit(MerchantRecipe)");
        assertThat(CraftMerchantRecipe.class.getSuperclass()).isEqualTo(MerchantRecipe.class);
    }

    @Test
    void everySoundGoesBothWays() {
        for (Sound sound : Sound.values()) {
            SoundEvent event = CraftSound.bukkitToMinecraft(sound);
            assertThat(CraftSound.minecraftToBukkit(event)).isEqualTo(sound);
        }
        Holder<SoundEvent> holder = CraftSound.bukkitToMinecraftHolder(Sound.ENTITY_PIG_AMBIENT);
        assertThat(holder.value()).isSameAs(CraftSound.bukkitToMinecraft(Sound.ENTITY_PIG_AMBIENT));
        assertThat(CraftSound.getSound(Sound.ENTITY_PIG_AMBIENT)).isEqualTo("entity.pig.ambient");
    }

    @Test
    void everyParticleGoesBothWays() {
        for (Particle particle : Particle.values()) {
            ParticleType<?> type = CraftParticle.bukkitToMinecraft(particle);
            assertThat(CraftParticle.minecraftToBukkit(type)).isEqualTo(particle);
        }
    }

    @Test
    void particleDataBecomesTheGamesOptions() {
        DustParticleOptions dust =
                (DustParticleOptions)
                        CraftParticle.createParticleParam(
                                Particle.DUST, new Particle.DustOptions(Color.RED, 2f));
        assertThat(dust.getColor().x()).isEqualTo(1f);
        assertThat(dust.getColor().y()).isZero();
        assertThat(dust.getScale()).isEqualTo(2f);
        ParticleOptions transition =
                CraftParticle.createParticleParam(
                        Particle.DUST_COLOR_TRANSITION,
                        new Particle.DustTransition(Color.RED, Color.BLUE, 1f));
        assertThat(transition).isInstanceOf(DustColorTransitionOptions.class);
        assertThat(((DustColorTransitionOptions) transition).getToColor().z()).isEqualTo(1f);
        assertThat(CraftParticle.createParticleParam(Particle.FLAME, null))
                .isSameAs(CraftParticle.bukkitToMinecraft(Particle.FLAME));
        assertThat(CraftParticle.createParticleParam(Particle.SCULK_CHARGE, 0.5f).getType())
                .isSameAs(
                        BuiltInRegistries.PARTICLE_TYPE.get(
                                net.minecraft.resources.ResourceLocation.parse("sculk_charge")));
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> CraftParticle.createParticleParam(Particle.DUST, null))
                .hasMessageContaining("missing required data");
    }

    @Test
    void theLegacyLookupsOfWrappedBlockDataExistAndRefuse() throws Exception {
        Class<?> numbers = org.bukkit.craftbukkit.util.CraftMagicNumbers.class;
        assertThat(statics(numbers))
                .contains("byte toLegacyData(BlockState)", "BlockState getBlock(Material,byte)");
        org.assertj.core.api.Assertions.assertThatThrownBy(
                        () -> org.bukkit.craftbukkit.util.CraftMagicNumbers.toLegacyData(null))
                .isInstanceOf(UnsupportedOperationException.class);
    }
}
