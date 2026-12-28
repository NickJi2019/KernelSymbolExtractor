/*
 * Wraps the raw SLEIGH runtime used to decode AArch64 instructions.
 */

package io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.support.RuntimeFault;

import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.app.plugin.processors.sleigh.SleighLanguage;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.address.Address;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.lang.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.mem.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.sleigh.vendor.ghidra.program.model.pcode.PcodeOp;
import java.nio.*;
import java.util.*;

/** Private runtime entry; upstream types never enter the neutral SPI. */
public final class RawSleighRuntime implements AutoCloseable {
    private SleighLanguage language;
    private final Thread thread = Thread.currentThread();
    private final Map<Long, byte[]> seen = new HashMap<>();
    private boolean poisoned;

    /** Loads a SLEIGH language definition and initializes its raw runtime. */
    public RawSleighRuntime(byte[] sla) throws Exception {
        language = new SleighLanguage(sla);
    }

    /** Checks cancellation before continuing a runtime operation. */
    private void check() throws java.io.InterruptedIOException {
        if (Thread.currentThread() != thread) throw new IllegalStateException("THREAD_VIOLATION");
        if (language == null) throw new IllegalStateException("CLOSED");
        if (poisoned) throw new IllegalStateException("SEMANTIC_CONTRACT");
        if (thread.isInterrupted()) throw new java.io.InterruptedIOException();
    }

    /** Returns the named SLEIGH register. */
    public Register register(String name) throws Exception {
        check();
        return language.getRegister(name);
    }

    /** Returns the identifier of the SLEIGH code address space. */
    public int codeSpaceId() throws Exception {
        check();
        return language.getDefaultSpace().getSpaceID();
    }

    /** Returns the identifier of the SLEIGH data address space. */
    public int dataSpaceId() throws Exception {
        check();
        return language.getDefaultDataSpace().getSpaceID();
    }

    /** Lifts instruction words at a program counter into raw p-code operations. */
    public PcodeOp[] lift(int[] words, long pc) throws Exception {
        check();
        if (words.length != 4 || pc < 0 || (pc & 3) != 0 || pc > Long.MAX_VALUE - 16)
            throw new IllegalArgumentException("SEMANTIC_CONTRACT");
        var bytes = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN);
        for (int word : words) bytes.putInt(word);
        byte[] prior = seen.get(pc);
        if (prior != null && !Arrays.equals(prior, bytes.array())) {
            poisoned = true;
            throw new IllegalStateException("SEMANTIC_CONTRACT");
        }
        if (Boolean.getBoolean("kse.debug.semanticLimits") && prior == null && seen.size() == 1024) throw new RuntimeFault(RuntimeFault.Code.BUDGET);
        seen.putIfAbsent(pc, bytes.array());
        var address = language.getDefaultSpace().getAddress(pc);
        var buffer = new ByteMemBufferImpl(address, bytes.array(), false);
        var processor = new ProcessorContextImpl(language);
        var prototype = language.parse(buffer, processor, false);
        if (prototype.getLength() != 4
                || prototype.hasDelaySlots()
                || prototype.hasNext2Dependency())
            throw new IllegalStateException("SEMANTIC_CONTRACT");
        var parser = prototype.getParserContext(buffer, processor);
        InstructionContext context =
                new InstructionContext() {
                    /** Returns the current instruction address in the raw runtime. */
                    public Address getAddress() {
                        return address;
                    }

                    /** Returns the parser context associated with the current instruction. */
                    public ParserContext getParserContext() {
                        return parser;
                    }

                    /** Returns the parser context associated with a specified address. */
                    public ParserContext getParserContext(Address other)
                            throws UnknownContextException {
                        if (!address.equals(other))
                            throw new UnknownContextException("outside window context");
                        return parser;
                    }
                };
        PcodeOp[] result = prototype.getPcode(context);
        if (result.length > 256) throw new RuntimeFault(RuntimeFault.Code.BUDGET);
        check();
        return result;
    }

    /** Closes the raw SLEIGH runtime and releases its resources. */
    public void close() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("THREAD_VIOLATION");
        language = null;
        seen.clear();
    }
}
