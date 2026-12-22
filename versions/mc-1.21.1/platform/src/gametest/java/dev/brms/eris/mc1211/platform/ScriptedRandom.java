// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.mc1211.platform;

import net.minecraft.util.RandomSource;
import net.minecraft.world.level.levelgen.PositionalRandomFactory;

/**
 * A random source for driving a block tick on purpose: every roll is 0 (every "chance" succeeds)
 * and every float is high (no rain removal).
 */
public final class ScriptedRandom implements RandomSource {

    /** Rolls taken, so a test can see that two runs consumed the same ones. */
    public int rolls;

    /** What the first bounded roll answers, to pick a branch; later ones answer 0. */
    public int first;

    @Override
    public RandomSource fork() {
        return this;
    }

    @Override
    public PositionalRandomFactory forkPositional() {
        throw new UnsupportedOperationException();
    }

    @Override
    public void setSeed(long seed) {}

    @Override
    public int nextInt() {
        rolls++;
        return 0;
    }

    @Override
    public int nextInt(int bound) {
        rolls++;
        int answer = first;
        first = 0;
        return answer;
    }

    @Override
    public long nextLong() {
        rolls++;
        return 0L;
    }

    @Override
    public boolean nextBoolean() {
        rolls++;
        return false;
    }

    @Override
    public float nextFloat() {
        rolls++;
        return 0.99f;
    }

    @Override
    public double nextDouble() {
        rolls++;
        return 0.99;
    }

    @Override
    public double nextGaussian() {
        rolls++;
        return 0.0;
    }
}
