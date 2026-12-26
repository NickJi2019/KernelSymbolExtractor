/*
 * Provides typed runtime faults and controlled fault injection points for decoder tests.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.support;

/** Internal to the isolated adaptation; the SPI adapter owns external classification. */
public final class RuntimeFault extends RuntimeException {
    /** Identifies runtime fault categories surfaced by the SLEIGH adapter. */
    public enum Code {
        TRANSLATE,
        BUDGET,
        CANCELLED
    }

    public final Code code;

    /** Creates a runtime fault with the specified category. */
    public RuntimeFault(Code code) {
        super(code.name());
        this.code = code;
    }

    /** Wraps an underlying exception as a runtime fault. */
    private RuntimeFault(Exception cause) {
        super("TRANSLATE", cause);
        code = Code.TRANSLATE;
    }

    /** Preserves an exception as the matching runtime fault when possible. */
    public static RuntimeFault preserve(Exception cause) {
        return cause instanceof RuntimeFault fault ? fault : new RuntimeFault(cause);
    }

    /** Triggers the configured failure point before emitting the requested number of tokens. */
    public static void beforeEmit(int count) {
        if (Thread.currentThread().isInterrupted()) throw new RuntimeFault(Code.CANCELLED);
        if (count >= 256) throw new RuntimeFault(Code.BUDGET);
    }
}
