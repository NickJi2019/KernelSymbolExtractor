/*
 * Discovers the available ARM64 decoder implementation.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder;

import java.util.ServiceLoader;
import java.util.ServiceConfigurationError;

/** Selects exactly one same-version internal adapter, never a fallback implementation. */
public final class Aarch64DecoderDiscovery {
    /** Prevents construction of this static decoder-discovery utility. */
    private Aarch64DecoderDiscovery() {}

    /** Returns a factory for the discovered decoder implementation. */
    public static Aarch64Decoder.Factory discover() {
        try {
            var factories =
                    ServiceLoader.load(
                                    Aarch64Decoder.Factory.class,
                                    Aarch64Decoder.class.getClassLoader())
                            .iterator();
            if (!factories.hasNext())
                return () ->
                        new Aarch64Decoder.OpenResult.Failed(
                                Aarch64Decoder.Failure.NATIVE_UNAVAILABLE);
            var factory = factories.next();
            if (factories.hasNext())
                return () ->
                        new Aarch64Decoder.OpenResult.Failed(
                                Aarch64Decoder.Failure.SEMANTIC_CONTRACT);
            return factory;
        } catch (ServiceConfigurationError | LinkageError failure) {
            return () ->
                    new Aarch64Decoder.OpenResult.Failed(Aarch64Decoder.Failure.NATIVE_UNAVAILABLE);
        }
    }
}
