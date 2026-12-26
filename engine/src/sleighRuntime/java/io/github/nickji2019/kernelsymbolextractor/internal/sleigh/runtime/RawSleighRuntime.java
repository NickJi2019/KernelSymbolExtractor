package io.github.nickji2019.kernelsymbolextractor.internal.sleigh.runtime;

import ghidra.app.plugin.processors.sleigh.SleighLanguage;
import ghidra.program.model.address.Address;
import ghidra.program.model.lang.*;
import ghidra.program.model.mem.*;
import ghidra.program.model.pcode.PcodeOp;
import java.nio.*;
import java.util.*;

/** Private runtime entry; upstream types never enter the neutral SPI. */
public final class RawSleighRuntime implements AutoCloseable {
    private SleighLanguage language;
    private final Thread thread = Thread.currentThread();
    private final Map<Long, byte[]> seen = new HashMap<>();
    private boolean poisoned;

    public RawSleighRuntime(byte[] sla) throws Exception { language = new SleighLanguage(sla); }

    private void check() throws java.io.InterruptedIOException {
        if (Thread.currentThread() != thread) throw new IllegalStateException("THREAD_VIOLATION");
        if (language == null) throw new IllegalStateException("CLOSED");
        if (poisoned) throw new IllegalStateException("SEMANTIC_CONTRACT");
        if (thread.isInterrupted()) throw new java.io.InterruptedIOException();
    }

    public Register register(String name) throws Exception { check(); return language.getRegister(name); }
    public int codeSpaceId() throws Exception { check(); return language.getDefaultSpace().getSpaceID(); }
    public int dataSpaceId() throws Exception { check(); return language.getDefaultDataSpace().getSpaceID(); }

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
        if (prior == null && seen.size() == 1024) throw new RuntimeFault(RuntimeFault.Code.BUDGET);
        seen.putIfAbsent(pc, bytes.array());
        var address = language.getDefaultSpace().getAddress(pc);
        var buffer = new ByteMemBufferImpl(address, bytes.array(), false);
        var processor = new ProcessorContextImpl(language);
        var prototype = language.parse(buffer, processor, false);
        if (prototype.getLength() != 4 || prototype.hasDelaySlots() || prototype.hasNext2Dependency())
            throw new IllegalStateException("SEMANTIC_CONTRACT");
        var parser = prototype.getParserContext(buffer, processor);
        InstructionContext context = new InstructionContext() {
            public Address getAddress() { return address; }
            public ProcessorContextView getProcessorContext() { return processor; }
            public MemBuffer getMemBuffer() { return buffer; }
            public ParserContext getParserContext() { return parser; }
            public ParserContext getParserContext(Address other) throws UnknownContextException {
                if (!address.equals(other)) throw new UnknownContextException("outside window context");
                return parser;
            }
        };
        PcodeOp[] result = prototype.getPcode(context, null);
        if (result.length > 256) throw new RuntimeFault(RuntimeFault.Code.BUDGET);
        check();
        return result;
    }

    public void close() {
        if (Thread.currentThread() != thread) throw new IllegalStateException("THREAD_VIOLATION");
        language = null;
        seen.clear();
    }
}
