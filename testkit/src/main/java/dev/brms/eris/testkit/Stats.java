// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.testkit;

import java.util.List;
import java.util.Locale;

/**
 * Summary of a sample.
 *
 * @param count number of values
 * @param mean arithmetic mean
 * @param stdDev sample standard deviation (0 for one value)
 * @param min smallest value
 * @param max largest value
 */
public record Stats(int count, double mean, double stdDev, double min, double max) {

    public static Stats of(List<Double> values) {
        if (values.isEmpty()) {
            throw new IllegalArgumentException("No values");
        }
        double mean = values.stream().mapToDouble(Double::doubleValue).average().orElseThrow();
        double sumSquares = values.stream().mapToDouble(v -> (v - mean) * (v - mean)).sum();
        double stdDev = values.size() > 1 ? Math.sqrt(sumSquares / (values.size() - 1)) : 0;
        return new Stats(
                values.size(),
                mean,
                stdDev,
                values.stream().mapToDouble(Double::doubleValue).min().orElseThrow(),
                values.stream().mapToDouble(Double::doubleValue).max().orElseThrow());
    }

    /** Standard error of the mean. */
    public double standardError() {
        return count > 1 ? stdDev / Math.sqrt(count) : 0;
    }

    @Override
    public String toString() {
        return String.format(
                Locale.ROOT,
                "%.3f +/- %.3f (min %.3f, max %.3f, n=%d)",
                mean,
                stdDev,
                min,
                max,
                count);
    }
}
