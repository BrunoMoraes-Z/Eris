// SPDX-License-Identifier: GPL-3.0-only

package dev.brms.eris.bridge;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Thread contract: the annotated method (or every method of the annotated type) must be called on
 * the server main thread only. Calling it elsewhere is a programming error.
 */
@Documented
@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.METHOD, ElementType.TYPE})
public @interface MainThread {}
