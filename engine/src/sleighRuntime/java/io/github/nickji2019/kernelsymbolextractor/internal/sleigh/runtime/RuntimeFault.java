package io.github.nickji2019.kernelsymbolextractor.internal.sleigh.runtime;

/** Internal to the isolated adaptation; the SPI adapter owns external classification. */
public final class RuntimeFault extends RuntimeException {
    public enum Code { TRANSLATE, BUDGET, CANCELLED }
    public final Code code;
    public RuntimeFault(Code code) { super(code.name()); this.code = code; }
    private RuntimeFault(Exception cause) { super("TRANSLATE", cause); code = Code.TRANSLATE; }
    public static RuntimeFault preserve(Exception cause) {
        return cause instanceof RuntimeFault fault ? fault : new RuntimeFault(cause);
    }
    public static void beforeEmit(int count) {
        if (Thread.currentThread().isInterrupted()) throw new RuntimeFault(Code.CANCELLED);
        if (count >= 256) throw new RuntimeFault(Code.BUDGET);
    }
}
