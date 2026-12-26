//package io.github.nickji2019.kernelsymbolextractor;
//
//import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
//import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRange;
//import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
//import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
//import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
//import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
//import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
//import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
//import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
//import org.junit.jupiter.api.Test;
//import static org.junit.jupiter.api.Assertions.*;
//
//final class CodeRecordProtocolTest {
//    private static final CodeRange RANGE = new CodeRange(UInt64.fromBits(64), UInt64.fromBits(72));
//    private static final KernelRecord.SourceRef SOURCE = new KernelRecord.SourceRef(0, 0);
//
//    private static KernelRecord.CodeWord word(long pc) {
//        return new KernelRecord.CodeWord(SOURCE, new CodeWordRecord(UInt64.fromBits(pc),
//                UInt64.fromBits(pc), 0xd503201f, new CodeWordRecord.Decode.Other()));
//    }
//
//    private static RecordProtocolSink opened() throws Exception {
//        RecordProtocolSink sink = new RecordProtocolSink(RANGE, UInt64.fromBits(0), record -> {});
//        sink.accept(new KernelRecord.ProviderBegin(0, ProviderKind.ARM64_DISASSEMBLY));
//        sink.accept(new KernelRecord.SourceBegin(SOURCE, SourceKind.ARM64_IMAGE));
//        return sink;
//    }
//
//    @Test void rejectsSkippedAndRepeatedPc() throws Exception {
//        assertThrows(IllegalStateException.class, () -> opened().accept(word(68)));
//        RecordProtocolSink sink = opened();
//        sink.accept(word(64));
//        assertThrows(IllegalStateException.class, () -> sink.accept(word(64)));
//    }
//
//    @Test void readySourceRequiresFullHalfOpenCoverage() throws Exception {
//        RecordProtocolSink sink = opened();
//        sink.accept(word(64));
//        assertThrows(IllegalStateException.class, () -> sink.accept(new KernelRecord.SourceEnd(
//                SOURCE, DetectedFormat.ARM64_IMAGE, SourceState.READY,
//                UInt64.fromBits(128), java.util.List.of(),
//                new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("provider.completed"))));
//    }
//}
