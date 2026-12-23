package io.github.nickji2019.kernelsymbolextractor.internal.bridge;

import java.util.Iterator;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;

/** Lazy per-call discovery for installed, same-version internal decoder adapters. */
@InternalEngineApi
public final class Aarch64DecoderDiscovery {
    private Aarch64DecoderDiscovery() {}
    public enum Failure { NATIVE_UNAVAILABLE, BACKEND_AMBIGUOUS, BACKEND_DISCOVERY_FAILED }
    public sealed interface Selection permits Ready, Unavailable {}
    public record Ready(Aarch64Decoder.Factory factory) implements Selection {
        public Ready { java.util.Objects.requireNonNull(factory); }
    }
    public record Unavailable(Failure failure) implements Selection {
        public Unavailable { java.util.Objects.requireNonNull(failure); }
    }
    /** Does not open a decoder. Call only after identifying an applicable Code execution path. */
    public static Selection discover() {
        try {
            Iterator<Aarch64Decoder.Factory> providers = ServiceLoader.load(Aarch64Decoder.Factory.class,
                    Aarch64DecoderDiscovery.class.getClassLoader()).iterator();
            if (!providers.hasNext()) return new Unavailable(Failure.NATIVE_UNAVAILABLE);
            Aarch64Decoder.Factory selected = providers.next();
            if (providers.hasNext()) return new Unavailable(Failure.BACKEND_AMBIGUOUS);
            return new Ready(selected);
        } catch (ServiceConfigurationError | RuntimeException | LinkageError failure) {
            java.util.Set<Throwable> seen = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
            for (Throwable cause = failure; cause != null && seen.add(cause); cause = cause.getCause())
                if (cause instanceof VirtualMachineError fatal) throw fatal;
            return new Unavailable(Failure.BACKEND_DISCOVERY_FAILED);
        }
    }
}
