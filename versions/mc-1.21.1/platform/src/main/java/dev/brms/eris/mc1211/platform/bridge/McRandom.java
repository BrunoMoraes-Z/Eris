// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform.bridge;

import java.util.random.RandomGenerator;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;

/** A caller's random as the game's, so a feature draws from it and not from the level's. */
final class McRandom implements RandomSource {

    private final RandomGenerator random;

    McRandom(RandomGenerator random) {
        this.random = random;
    }

    @Override
    public RandomSource fork() {
        return RandomSource.create(random.nextLong());
    }

    @Override
    public PositionalRandomFactory forkPositional() {
        return RandomSource.create(random.nextLong()).forkPositional();
    }

    /** Only a {@link java.util.Random} can be reseeded. */
    @Override
    public void setSeed(long seed) {
        if (!(random instanceof java.util.Random seeded)) {
            throw new UnsupportedOperationException("setSeed");
        }
        seeded.setSeed(seed);
    }

    @Override
    public int nextInt() {
        return random.nextInt();
    }

    @Override
    public int nextInt(int bound) {
        return random.nextInt(bound);
    }

    @Override
    public long nextLong() {
        return random.nextLong();
    }

    @Override
    public boolean nextBoolean() {
        return random.nextBoolean();
    }

    @Override
    public float nextFloat() {
        return random.nextFloat();
    }

    @Override
    public double nextDouble() {
        return random.nextDouble();
    }

    @Override
    public double nextGaussian() {
        return random.nextGaussian();
    }
}
