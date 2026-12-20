// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

/**
 * The border of one world (ADR-022). Reads are racy snapshots; setters are main-thread. {@code
 * ServerLevel}'s border is shared between dimensions only through a mod, so a bridge border is
 * addressed through its world.
 */
public interface WorldBorderBridge {

    /** The current diameter in blocks (during a resize, the interpolated value). */
    @AnyThread
    double size();

    /** Sets the diameter at once. */
    @MainThread
    void setSize(double size);

    /** Resizes to {@code size} over {@code seconds} (0 means at once). */
    @MainThread
    void setSize(double size, long seconds);

    @AnyThread
    double centerX();

    @AnyThread
    double centerZ();

    @MainThread
    void setCenter(double x, double z);

    @AnyThread
    double damageBuffer();

    @MainThread
    void setDamageBuffer(double blocks);

    @AnyThread
    double damageAmount();

    @MainThread
    void setDamageAmount(double perSecond);

    @AnyThread
    int warningDistance();

    @MainThread
    void setWarningDistance(int blocks);

    @AnyThread
    int warningTime();

    @MainThread
    void setWarningTime(int seconds);
}
