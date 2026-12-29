/*
 * Declares the internal bridge surface used to share engine operations between platform
 * integrations.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.bridge

/** JVM visibility is required for same-version platform and CLI bridges. */
@Target(AnnotationTarget.CLASS, AnnotationTarget.FUNCTION)
@Retention(AnnotationRetention.BINARY)
annotation class InternalEngineApi
