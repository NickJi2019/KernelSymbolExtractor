package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.io.RandomAccessFile;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

public final class AndroidKernelExtractorsTest {
    @Test public void androidAnalyzerReturnsTypedNoInputFact() {
        FactQuery.MemberOffset query = FactQuery.memberOffset("task_struct", "pid");
        ExtractionOutcome<CombinedFactReport> outcome = AndroidKernelExtractors.analyzer()
                .analyze(AnalysisRequest.of(query), List.of(), List.of());
        assertTrue(String.valueOf(outcome), outcome instanceof ExtractionOutcome.Completed<?>);
        FactResult<FactValue.OffsetValue> result = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome)
                .report().result(query);
        assertEquals(FactState.NO_CANDIDATE, result.state());
        assertEquals(FactAttempt.State.NO_INPUT, result.attempts().get(0).state());
        assertFalse(result.usable());
    }

    @Test public void androidProviderAdapterDeclaresTypedQuerySupport() {
        FactQuery.MemberOffset query = FactQuery.memberOffset("foo", "bar");
        BtfMaterial empty = new BtfMaterial(SourceKind.RAW_BTF, DetectedFormat.RAW_BTF,
                BtfTarget.AARCH64_LE, SourceState.EMPTY,
                new io.github.nickji2019.kernelsymbolextractor.api.id.StableCode("btf.empty"),
                UInt64.fromBits(0), List.of(), null);
        AndroidBtfProvider provider = new AndroidBtfProvider();
        assertEquals(ProviderKind.BTF, provider.kind());
        assertTrue(provider.supports(query, new BtfInput.Materials(List.of(empty))));
    }

    @Test public void engineSymbolStreamAcceptsMoreThanOldTextLimits() {
        byte[] first = "1000 T target\n".getBytes(StandardCharsets.US_ASCII);
        byte[] row = ("1000 T filler" + "x".repeat(57) + "\n")
                .getBytes(StandardCharsets.US_ASCII);
        long size = first.length + 1_000_001L * row.length;
        assertTrue(size > 64L * 1024 * 1024);
        AtomicInteger closes = new AtomicInteger();
        ArtifactSource source = () -> new ArtifactSource.ReadLease() {
            @Override public long size() { return size; }
            @Override public ByteChunk readFully(long offset, int length) {
                byte[] bytes = new byte[length];
                for (int i = 0; i < length; i++) {
                    long at = offset + i;
                    bytes[i] = at < first.length ? first[(int) at]
                            : row[(int) ((at - first.length) % row.length)];
                }
                return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
            }
            @Override public void close() { closes.incrementAndGet(); }
        };
        AtomicInteger matches = new AtomicInteger();
        AtomicReference<KernelRecord.SourceEnd> end = new AtomicReference<>();
        ExtractionOutcome<AnalysisSummary> outcome = KernelExtractors.scanSymbols(
                new SymbolInput.SystemMap(source),
                new SymbolSelection.ExactName("target", SymbolFilter.any()), record -> {
                    if (record instanceof KernelRecord.SymbolMatch) matches.incrementAndGet();
                    if (record instanceof KernelRecord.SourceEnd sourceEnd) end.set(sourceEnd);
                });
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        assertEquals(1, matches.get());
        assertEquals(SourceState.READY, end.get().state());
        assertEquals(1, closes.get());
    }

    @Test public void realA301soBootProducesTypedBtfAndSymbolFacts() {
        String image = System.getenv("KSE_TEST_BOOT_IMAGE");
        assumeTrue(image != null && Files.isRegularFile(Path.of(image)));
        ArtifactSource boot = () -> {
            RandomAccessFile file = new RandomAccessFile(image, "r");
            return new ArtifactSource.ReadLease() {
                @Override public long size() {
                    try { return file.length(); }
                    catch (java.io.IOException error) { throw new IllegalStateException(error); }
                }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException { file.close(); }
            };
        };
        FactQuery.TypeSize size = FactQuery.typeSize("cred");
        FactQuery.SymbolLookup address = FactQuery.symbol("init_cred", AddressSpace.TEXT_RELATIVE);
        AnalysisRequest request = AnalysisRequest.of(size, address);
        ExtractionOutcome<CombinedFactReport> outcome = AndroidKernelExtractors.analyzer().analyze(request,
                List.of(KernelInput.androidBoot(boot, BtfTarget.AARCH64_LE, UInt64.fromBits(0))), List.of());
        assertTrue(String.valueOf(outcome), outcome instanceof ExtractionOutcome.Completed<?>);
        FactReport report = ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertTrue(report.result(size).toString(), report.result(size).usable());
        assertTrue(report.result(address).toString(), report.result(address).usable());
        assertEquals(UInt64.fromBits(176), report.result(size).candidates().get(0).value().value());
    }
}
