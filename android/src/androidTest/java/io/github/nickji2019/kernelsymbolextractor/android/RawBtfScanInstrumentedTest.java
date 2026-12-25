package io.github.nickji2019.kernelsymbolextractor.android;

import android.os.Build;
import android.os.Bundle;
import android.os.Debug;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfConversionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfInput;
import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CandidateEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ContributionRole;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ExtractionDiagnostic;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactScope;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutMember;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryEvidence;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryStatus;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SourceAttempt;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ValueCandidate;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ViewProvenance;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ViewTerminal;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecordSink;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelResource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.resource.StaticDataInput;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.BtfScanCoordinator;
import io.github.nickji2019.kernelsymbolextractor.internal.provider.btf.BtfScanMetrics;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.zip.GZIPOutputStream;
import org.junit.Test;
import org.junit.runner.RunWith;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

@RunWith(AndroidJUnit4.class)
public final class RawBtfScanInstrumentedTest {
    private static final VerificationPolicy POLICY =
            new VerificationPolicy.RequireIndependentFamilies(1);

    @Test public void smallRawBtfTargetOnArm64Art() throws Exception {
        String fixtureDigest = sha256(virtualBtf(1, 8, new Measurements(true), true));
        assertEquals(fixtureDigest, requireArg("fixtureSha256"));
        runStart("btf-raw-small", fixtureDigest, "btf-type-size-target-v1");
        assertRawTailOracle(1, 8, 0, 1);
        Measurements measure = new Measurements();
        assertTailType(virtualBtf(1, 8, measure, true), measure, 24);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        measure.mark("complete-clean");
        runEnd("btf-raw-small", measure);
    }

    private static final class Measurements {
        long heapHighWater;
        long nativeHighWater;
        int maxRead;
        final AtomicInteger opens = new AtomicInteger();
        final AtomicInteger closes = new AtomicInteger();
        final AtomicInteger reads = new AtomicInteger();
        final int pid = android.os.Process.myPid();
        final boolean silent;
        Measurements() { this(false); }
        Measurements(boolean silent) { this.silent = silent; }
        void mark(String event) {
            if (silent) return;
            sample();
            long vmHwm = statusKb("VmHWM");
            long vmRss = statusKb("VmRSS");
            assertTrue("VmHWM is unavailable", vmHwm > 0);
            assertTrue("VmRSS is unavailable", vmRss > 0);
            Debug.MemoryInfo memory = new Debug.MemoryInfo();
            Debug.getMemoryInfo(memory);
            System.out.println("KSE_E5B_SAMPLE event=" + event
                    + " pid=" + pid
                    + " vm_hwm=" + vmHwm
                    + " vm_rss=" + vmRss
                    + " heap_used=" + (Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory())
                    + " heap_committed=" + Runtime.getRuntime().totalMemory()
                    + " heap_max=" + Runtime.getRuntime().maxMemory()
                    + " native_heap=" + Debug.getNativeHeapAllocatedSize()
                    + " pss=" + memory.getTotalPss()
                    + " app_tmp_bytes=" + appTmpObservedBytes()
                    + " max_read=" + maxRead + " opens=" + opens.get() + " closes=" + closes.get());
        }
        void sample() {
            Runtime runtime = Runtime.getRuntime();
            heapHighWater = Math.max(heapHighWater,
                    runtime.totalMemory() - runtime.freeMemory());
            nativeHighWater = Math.max(nativeHighWater, Debug.getNativeHeapAllocatedSize());
        }
        void read(int length) {
            boolean first = maxRead == 0;
            maxRead = Math.max(maxRead, length);
            sample();
            int count = reads.incrementAndGet();
            if (!silent && (first || count % 64 == 0)) mark("source-read-" + count);
        }
    }

    @Test public void valid129MiBStringFindsTailTypeOnArm64Art() throws Exception {
        String fixtureDigest = sha256(virtualBtf(1, 129 * 1024 * 1024,
                new Measurements(true), true));
        assertEquals(fixtureDigest, requireArg("fixtureSha256"));
        runStart("btf-string-129m", fixtureDigest, "btf-type-size-target-v1");
        assertRawTailOracle(1, 129 * 1024 * 1024, 0, 129 * 1024 * 1024 - 7);
        Measurements measure = new Measurements();
        assertTailType(virtualBtf(1, 129 * 1024 * 1024, measure, true), measure, 24);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        measure.mark("complete-clean");
        runEnd("btf-string-129m", measure);
    }

    @Test public void validMillionAndOneTypesFindsTailTypeOnArm64Art() throws Exception {
        String fixtureDigest = sha256(virtualBtf(1_000_001, 11,
                new Measurements(true), true));
        assertEquals(fixtureDigest, requireArg("fixtureSha256"));
        runStart("btf-types-1000001", fixtureDigest, "btf-type-size-target-v1");
        assertRawTailOracle(1_000_001, 11, 1_000_000, 4);
        Measurements measure = new Measurements();
        assertTailType(virtualBtf(1_000_001, 11, measure, true), measure,
                24L + 1_000_000L * 16L);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        measure.mark("complete-clean");
        runEnd("btf-types-1000001", measure);
    }

    @Test public void realPixel5BtfSingleTargetOnArm64Art() {
        File live = stagedFixture();
        String digest = requireArg("fixtureSha256");
        runStart("pixel5-live-btf", digest, "task-struct-layout-size-v1");
        assertEquals(digest, sha256(live));
        AnalysisRequest request = new AnalysisRequest(List.of(
                FactQuery.structLayout("task_struct", POLICY),
                FactQuery.typeSize("task_struct", POLICY)));
        Measurements metrics = new Measurements();
        metrics.mark("before-extract");
        final long[] values = {0};
        final SourceState[] source = {null};
        ExtractionOutcome<AnalysisSummary> outcome = AndroidBtfConversions.scanFromSysfsVmlinux(
                request, fileSource(live, metrics), BtfTarget.AARCH64_LE, record -> {
                    metrics.mark(record.getClass().getSimpleName());
                    if (record instanceof KernelRecord.FactEnd.Value) values[0]++;
                    if (record instanceof KernelRecord.SourceEnd end) source[0] = end.state();
                });
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, source[0]);
        assertEquals(2, values[0]);
        assertEquals(1, metrics.opens.get());
        assertEquals(1, metrics.closes.get());
        logProducer(((ExtractionOutcome.Completed<AnalysisSummary>) outcome).report().producer());
        runEnd("pixel5-live-btf", metrics);
    }

    @Test public void realA301BootPublicObjectHandoffOnArm64Art() throws Exception {
        File boot = stagedFixture();
        String digest = requireArg("fixtureSha256");
        runStart("a301-public-object-handoff", digest, "a301-init-cred-object-v1");
        assertEquals(digest, sha256(boot));
        Measurements metrics = new Measurements();
        ArtifactSource source = fileSource(boot, metrics);
        FactQuery.InitializedObject object = FactQuery.initializedObject("init_cred", "cred", POLICY);
        AnalysisRequest request = new AnalysisRequest(List.of(object,
                FactQuery.structLayout(object.scope(), object.typeName(), object.verification()),
                FactQuery.symbol(object.scope(), object.symbolName(), AddressSpace.TEXT_RELATIVE,
                        object.verification())));
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.androidBoot(source));
        assertTrue(preparation instanceof PreparationOutcome.Ready);
        metrics.mark("boot-btf-resource-preparation-complete");
        PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources();
        ProviderFactReport btf;
        try {
            Arm64Image image = (Arm64Image) owner.resources().get(0);
            btf = completed(KernelExtractors.btf().extract(request, image));
        } finally {
            owner.close();
        }
        metrics.mark("direct-btf-provider-complete");
        PreparationOutcome symbolPreparation = KernelResources.prepare(KernelSource.androidBoot(source));
        assertTrue(symbolPreparation instanceof PreparationOutcome.Ready);
        PreparedResources symbolOwner = ((PreparationOutcome.Ready) symbolPreparation).resources();
        ProviderFactReport symbols;
        try {
            Arm64Image symbolImage = (Arm64Image) symbolOwner.resources().get(0);
            symbols = completed(KernelExtractors.symbols().extract(request, symbolImage));
        } finally {
            symbolOwner.close();
        }
        metrics.mark("direct-symbol-provider-complete");
        CombinedFactReport dependencies = completed(KernelExtractors.merge(request,
                List.of(btf, symbols)));
        metrics.mark("dependency-merge-complete");
        ProviderFactReport data = completed(KernelExtractors.staticData().extract(request,
                new StaticDataInput.AndroidBootWithFacts(source, UInt64.fromBits(0), dependencies)));
        metrics.mark("direct-static-data-provider-complete");
        CombinedFactReport direct = completed(KernelExtractors.merge(request,
                List.of(btf, symbols, data)));
        metrics.mark("direct-report-merge-complete");
        PreparationOutcome analysisPreparation = KernelResources.prepare(KernelSource.androidBoot(source));
        assertTrue(String.valueOf(analysisPreparation), analysisPreparation instanceof PreparationOutcome.Ready);
        CombinedFactReport analyzed;
        try (PreparedResources analysisOwner =
                ((PreparationOutcome.Ready) analysisPreparation).resources()) {
            List<KernelResource> resources = analysisOwner.resources();
            var offsets = resources.stream().filter(Arm64Image.class::isInstance)
                    .map(Arm64Image.class::cast).collect(java.util.stream.Collectors.toMap(
                            image -> image, image -> UInt64.fromBits(0)));
            analyzed = completed(KernelExtractors.analyzer().analyzePrepared(
                    request, resources, offsets, List.of()));
        }
        metrics.mark("analyzer-complete");
        assertTrue(direct.result(object).usable());
        FactValue.InitializedObjectValue value = (FactValue.InitializedObjectValue)
                direct.result(object).candidates().get(0).value();
        assertEquals(176L, value.value().byteSize().toBits());
        assertEquals(List.of(ProviderKind.BTF, ProviderKind.STATIC_DATA, ProviderKind.SYMBOL),
                orderedProviderKinds(direct.attempts()));
        assertEquals(3, direct.attempts().size());
        assertEquals("provider attempts", attemptParity(direct), attemptParity(analyzed));
        assertEquals(3, direct.sources().size());
        assertEquals("source attempts", sourceParity(direct), sourceParity(analyzed));
        for (FactQuery<?> query : request.queries())
            assertEquals("fact semantics for " + query, factParity(direct.result(query)),
                    factParity(analyzed.result(query)));
        logProducer(direct.producer());
        assertTrue(metrics.opens.get() > 0);
        assertEquals(metrics.opens.get(), metrics.closes.get());
        runEnd("a301-public-object-handoff", metrics);
    }

    @Test public void realIssue798BootSkipsInSpanMagicOnArm64Art() {
        File boot = stagedFixture();
        String digest = requireArg("fixtureSha256");
        runStart("issue-798-embedded-btf", digest, "issue-798-btf-span-v1");
        assertEquals(digest, sha256(boot));
        Measurements metrics = new Measurements();
        ArtifactSource source = fileSource(boot, metrics);
        metrics.mark("before-conversion");
        BtfConversionOutcome conversion = AndroidBtfConversions.fromAndroidBoot(source,
                BtfTarget.AARCH64_LE);
        assertTrue("public conversion did not complete",
                conversion instanceof BtfConversionOutcome.Completed);
        BtfMaterial material = ((BtfConversionOutcome.Completed) conversion).material();
        assertEquals(SourceState.READY, material.state());
        assertEquals(5_638_518, material.data().size());
        metrics.mark("conversion-complete");

        FactQuery.TypeSize taskSize = FactQuery.typeSize("task_struct", POLICY);
        FactQuery.MemberOffset taskMm = FactQuery.memberOffset("task_struct", List.of("mm"), POLICY);
        FactQuery.TypeSize credSize = FactQuery.typeSize("cred", POLICY);
        AnalysisRequest request = new AnalysisRequest(List.of(taskSize, taskMm, credSize));
        final long[] values = {-1, -1, -1};
        final SourceState[] sourceState = {null};
        final ProviderTerminalState[] providerState = {null};
        final int[] factValues = {0};
        metrics.mark("before-public-scan");
        ExtractionOutcome<AnalysisSummary> outcome = AndroidBtfConversions.scanFromAndroidBoot(
                request, source, BtfTarget.AARCH64_LE, record -> {
                    metrics.mark(record.getClass().getSimpleName());
                    if (record instanceof KernelRecord.ScalarCandidate candidate) {
                        long value = ((FactValue.OffsetValue) candidate.value()).value().toBits();
                        if (candidate.query().equals(taskSize)) values[0] = value;
                        else if (candidate.query().equals(taskMm)) values[1] = value;
                        else if (candidate.query().equals(credSize)) values[2] = value;
                    }
                    if (record instanceof KernelRecord.SourceEnd end) sourceState[0] = end.state();
                    if (record instanceof KernelRecord.ProviderEnd end) providerState[0] = end.terminal();
                    if (record instanceof KernelRecord.FactEnd.Value) factValues[0]++;
                });
        assertTrue("public scan did not complete", outcome instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, sourceState[0]);
        assertEquals(ProviderTerminalState.COMPLETED, providerState[0]);
        assertArrayEquals(new long[] {4_800, 1_440, 176}, values);
        assertEquals(3, factValues[0]);
        assertEquals(metrics.opens.get(), metrics.closes.get());
        logProducer(((ExtractionOutcome.Completed<AnalysisSummary>) outcome).report().producer());
        runEnd("issue-798-embedded-btf", metrics);
    }

    @SuppressWarnings("unchecked")
    private static <T> T completed(ExtractionOutcome<T> outcome) {
        assertTrue("expected completed public extraction", outcome instanceof ExtractionOutcome.Completed<?>);
        return ((ExtractionOutcome.Completed<T>) outcome).report();
    }

    private static void runStart(String target, String fixture, String request) {
        Bundle args = InstrumentationRegistry.getArguments();
        String runId = args.getString("kseRunId");
        assertTrue("host runner must provide a unique run id", runId != null && !runId.isEmpty());
        assertTrue("host runner must provide fixture identity", fixture != null && !fixture.isEmpty());
        assertTrue("host runner must provide request revision", request != null && !request.isEmpty());
        assertEquals(request, args.getString("requestRevision"));
        assertTrue("host runner must provide serial", args.getString("kseSerial") != null);
        assertTrue("host runner must provide AVD name", args.getString("kseAvdName") != null);
        String libraryArtifactDigest = requireArg("kseLibraryArtifactSha256");
        String instrumentationApkDigest = requireArg("kseInstrumentationApkSha256");
        android.content.Context instrumentationContext =
                InstrumentationRegistry.getInstrumentation().getContext();
        android.content.pm.ApplicationInfo installedInstrumentation =
                instrumentationContext.getApplicationInfo();
        File installedApk = new File(installedInstrumentation.sourceDir);
        String installedApkDigest = sha256(installedApk);
        assertEquals("installed instrumentation APK differs from host APK",
                instrumentationApkDigest, installedApkDigest);
        String suppliedDigest = args.getString("fixtureSha256");
        if (suppliedDigest != null)
            assertEquals("host/device fixture digest mismatch", suppliedDigest, fixture);
        System.out.println("KSE_E5B_START target=" + target + " run_id=" + runId
                + " serial=" + args.getString("kseSerial") + " avd=" + args.getString("kseAvdName")
                + " fixture=" + fixture + " request=" + request
                + " library_artifact=" + libraryArtifactDigest
                + " instrumentation_package=" + installedInstrumentation.packageName
                + " instrumentation_apk_sha256=" + installedApkDigest
                + " instrumentation_apk_path=" + installedApk.getAbsolutePath()
                + " pid=" + android.os.Process.myPid() + " start_ticks=" + processStartTicks()
                + " abi=" + Build.SUPPORTED_ABIS[0] + " sdk=" + Build.VERSION.SDK_INT
                + " fingerprint=" + Build.FINGERPRINT + " kernel=" + System.getProperty("os.version"));
        new Measurements().mark("before-work");
    }

    private static void logProducer(ExtractorBuildIdentity producer) {
        System.out.println("KSE_E5B_BUILD version=" + producer.version()
                + " coordinate=" + producer.rootCoordinate()
                + " commit=" + producer.sourceCommit()
                + " tree=" + producer.sourceTreeState());
    }

    private static void runEnd(String target, Measurements measure) {
        measure.mark("after-work");
        System.out.println("KSE_E5B_RESULT target=" + target + " pid=" + android.os.Process.myPid()
                + " start_ticks=" + processStartTicks() + " max_read=" + measure.maxRead
                + " opens=" + measure.opens.get() + " closes=" + measure.closes.get());
    }

    private static File stagedFixture() {
        String path = InstrumentationRegistry.getArguments().getString("kseFixturePath");
        assertTrue("host runner must stage fixture under a run-id directory", path != null
                && path.startsWith("/data/local/tmp/kse-e5b-"));
        File file = new File(path);
        assertTrue("run-id fixture must exist", file.isFile());
        return file;
    }

    private static void assertTailType(ArtifactSource source, Measurements measure, long expectedOffset)
            throws Exception {
        measure.mark("before-scan");
        AnalysisRequest request = AnalysisRequest.of(FactQuery.typeSize("target", POLICY));
        final KernelRecord.FactEnd[] fact = new KernelRecord.FactEnd[1];
        final KernelRecord.ScalarCandidate[] candidate = new KernelRecord.ScalarCandidate[1];
        final SourceState[] state = new SourceState[1];
        final ProviderTerminalState[] provider = new ProviderTerminalState[1];
        ExtractionOutcome<AnalysisSummary> outcome = scanPreparedRaw(request, source, record -> {
                    measure.mark(record.getClass().getSimpleName());
                    if (record instanceof KernelRecord.FactEnd end) fact[0] = end;
                    if (record instanceof KernelRecord.ScalarCandidate found) candidate[0] = found;
                    if (record instanceof KernelRecord.SourceEnd end) state[0] = end.state();
                    if (record instanceof KernelRecord.ProviderEnd end) provider[0] = end.terminal();
                });
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        logProducer(((ExtractionOutcome.Completed<AnalysisSummary>) outcome).report().producer());
        assertEquals(SourceState.READY, state[0]);
        assertTrue(fact[0] instanceof KernelRecord.FactEnd.Value);
        assertEquals(ProviderTerminalState.COMPLETED, provider[0]);
        assertTrue(candidate[0] != null);
        assertTrue(candidate[0].value() instanceof FactValue.OffsetValue);
        FactValue.OffsetValue value = (FactValue.OffsetValue) candidate[0].value();
        assertEquals(OffsetBase.TYPE_SIZE, value.offsetBase());
        assertEquals(4L, value.value().toBits());
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        // The independent fixture geometry fixes the final INT record's byte offset.
        assertTrue(candidate[0].location() instanceof EvidenceLocation.ArtifactByteRange);
        assertEquals(expectedOffset,
                ((EvidenceLocation.ArtifactByteRange) candidate[0].location()).offset().toBits());
        // BTF candidate evidence identifies the 12-byte common type header; the
        // independent raw oracle above separately checks the four-byte INT encoding.
        assertEquals(12L,
                ((EvidenceLocation.ArtifactByteRange) candidate[0].location()).length().toBits());
    }

    private static void assertRawTailOracle(int typeCount, int stringBytes,
            int expectedTypeIndex, int expectedNameOffset) {
        ArtifactSource raw = virtualBtf(typeCount, stringBytes, new Measurements(true), true);
        try (ArtifactSource.ReadLease lease = raw.openRead()) {
            ByteBuffer fields = ByteBuffer.wrap(bytes(lease.readFully(0, 24)))
                    .order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(0xeb9f, fields.getShort() & 0xffff);
            assertEquals(1, fields.get() & 0xff);
            assertEquals(0, fields.get() & 0xff);
            assertEquals(24, fields.getInt());
            assertEquals(0, fields.getInt());
            assertEquals(typeCount * 16L, fields.getInt());
            assertEquals(typeCount * 16L, fields.getInt());
            assertEquals(stringBytes, fields.getInt());
            long finalRecord = 24L + (long) expectedTypeIndex * 16L;
            ByteBuffer type = ByteBuffer.wrap(bytes(lease.readFully(finalRecord, 16)))
                    .order(ByteOrder.LITTLE_ENDIAN);
            assertEquals(expectedNameOffset, type.getInt());
            assertEquals(1 << 24, type.getInt());
            assertEquals(4, type.getInt());
            assertEquals(32, type.getInt());
            long stringStart = 24L + (long) typeCount * 16L + expectedNameOffset;
            assertArrayEquals(new byte[] {'t', 'a', 'r', 'g', 'e', 't', 0},
                    bytes(lease.readFully(stringStart, 7)));
            assertEquals(24L + (long) typeCount * 16L + stringBytes, lease.size());
        } catch (java.io.IOException failure) { throw new AssertionError("fixture oracle read failed", failure); }
    }

    private static byte[] bytes(ByteChunk chunk) {
        ByteBuffer buffer = chunk.asReadOnlyBuffer();
        byte[] result = new byte[buffer.remaining()];
        buffer.get(result);
        return result;
    }

    private static long processStartTicks() {
        try {
            String stat = new String(java.nio.file.Files.readAllBytes(new File("/proc/self/stat").toPath()),
                    java.nio.charset.StandardCharsets.US_ASCII);
            return Long.parseLong(stat.substring(stat.lastIndexOf(')') + 2).trim().split("\\s+")[19]);
        } catch (Exception failure) { throw new AssertionError("cannot read process starttime", failure); }
    }

    private static long statusKb(String key) {
        try {
            for (String line : java.nio.file.Files.readAllLines(new File("/proc/self/status").toPath()))
                if (line.startsWith(key + ":")) return Long.parseLong(line.replaceAll("[^0-9]", "").trim());
            return -1;
        } catch (Exception failure) { throw new AssertionError("cannot read " + key, failure); }
    }

    private static long appTmpObservedBytes() {
        File tmp = new File(System.getProperty("java.io.tmpdir"));
        File[] files = tmp.listFiles(file -> file.getName().startsWith("kse-"));
        long total = 0;
        if (files != null) for (File file : files) total += treeBytes(file);
        return total;
    }

    private static long treeBytes(File file) {
        if (file.isFile()) return file.length();
        File[] children = file.listFiles();
        long total = 0;
        if (children != null) for (File child : children) total += treeBytes(child);
        return total;
    }

    private static String requireArg(String key) {
        String value = InstrumentationRegistry.getArguments().getString(key);
        assertTrue("host runner must provide " + key, value != null && !value.isEmpty());
        return value;
    }

    private static String sha256(File file) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            try (java.io.InputStream input = new java.io.FileInputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                for (int count; (count = input.read(buffer)) != -1;) digest.update(buffer, 0, count);
            }
            StringBuilder result = new StringBuilder();
            for (byte value : digest.digest()) result.append(String.format(Locale.ROOT, "%02x", value));
            return result.toString();
        } catch (Exception failure) { throw new AssertionError("cannot hash fixture", failure); }
    }

    private static String sha256(byte[] bytes) {
        try {
            byte[] digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder result = new StringBuilder();
            for (byte value : digest) result.append(String.format(Locale.ROOT, "%02x", value));
            return result.toString();
        } catch (java.security.NoSuchAlgorithmException failure) {
            throw new AssertionError("SHA-256 unavailable", failure);
        }
    }

    private static String sha256(ArtifactSource source) {
        try {
            java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
            try (ArtifactSource.ReadLease lease = source.openRead()) {
                long size = lease.size();
                for (long offset = 0; offset < size;) {
                    int length = (int) Math.min(ByteChunk.MAX_BYTES, size - offset);
                    ByteBuffer bytes = lease.readFully(offset, length).asReadOnlyBuffer();
                    digest.update(bytes);
                    offset += length;
                }
            }
            StringBuilder result = new StringBuilder();
            for (byte value : digest.digest()) result.append(String.format(Locale.ROOT, "%02x", value));
            return result.toString();
        } catch (Exception failure) { throw new AssertionError("cannot hash virtual fixture", failure); }
    }

    @Test public void smallAndRealBtfHaveReadyFacts() throws Exception {
        Measurements small = new Measurements();
        scan(virtualBtf(1, 5, small), "int", small, true);
        File live = new File("/data/local/tmp/kse-pixel5-vmlinux.btf");
        assertTrue("Pixel_5 BTF snapshot must be staged on this AVD", live.isFile());
        Measurements real = new Measurements();
        scan(fileSource(live, real), "task_struct", real, true);
    }

    @Test public void realSysfsBtfStreamsLayoutAndScalarOnArm64Art() {
        File live = new File("/data/local/tmp/kse-pixel5-vmlinux.btf");
        assertTrue("Pixel_5 BTF snapshot must be staged on this AVD", live.isFile());
        AnalysisRequest request = new AnalysisRequest(List.of(
                FactQuery.structLayout("task_struct", POLICY),
                FactQuery.typeSize("task_struct", POLICY)));
        Measurements metrics = new Measurements();
        final long[] members = {0};
        final long[] candidates = {0};
        final long[] values = {0};
        final long[] scratchHighWater = {0};
        ExtractionOutcome<AnalysisSummary> outcome = AndroidBtfConversions.scanFromSysfsVmlinux(
                request, fileSource(live, metrics), BtfTarget.AARCH64_LE, record -> {
                    metrics.sample();
                    if (record instanceof KernelRecord.LayoutMember) members[0]++;
                    if (record instanceof KernelRecord.LayoutCandidateEnd) {
                        candidates[0]++;
                        File[] dirs = new File(System.getProperty("java.io.tmpdir"))
                                .listFiles(file -> file.getName().startsWith("kse-layout-"));
                        long currentScratch = 0;
                        if (dirs != null) for (File dir : dirs) {
                            currentScratch += new File(dir, "tokens").length();
                        }
                        scratchHighWater[0] = Math.max(scratchHighWater[0], currentScratch);
                    }
                    if (record instanceof KernelRecord.FactEnd.Value) values[0]++;
                });
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        assertTrue(members[0] > 0);
        assertTrue(candidates[0] > 0);
        assertEquals(2, values[0]);
        assertEquals(1, metrics.opens.get());
        assertEquals(1, metrics.closes.get());
        assertTrue(metrics.maxRead <= ByteChunk.MAX_BYTES);
        assertTrue(scratchHighWater[0] > 0);
        System.out.println("KSE_E2B_ANDROID members=" + members[0]
                + " heap_high_water=" + metrics.heapHighWater
                + " native_high_water=" + metrics.nativeHighWater
                + " scratch_high_water=" + scratchHighWater[0]
                + " max_source_read=" + metrics.maxRead);
    }

    @Test public void validInputsOverOldParserLimitsCompleteOnArm64Art() throws Exception {
        Measurements longStrings = new Measurements();
        scan(virtualBtf(1, 129 * 1024 * 1024, longStrings), "absent", longStrings, false);
        Measurements manyTypes = new Measurements();
        scan(virtualBtf(1_000_001, 5, manyTypes), "absent", manyTypes, false);
        assertInternalCacheBound(1, 129 * 1024 * 1024);
        assertInternalCacheBound(1_000_001, 5);
    }

    @Test public void explicitSysfsAndGzipImageRoutesCompleteOnArm64Art() throws Exception {
        File live = new File("/data/local/tmp/kse-pixel5-vmlinux.btf");
        assertTrue("Pixel_5 BTF snapshot must be staged on this AVD", live.isFile());
        AnalysisRequest request = AnalysisRequest.of(FactQuery.typeSize("task_struct", POLICY));
        Measurements real = new Measurements();
        final SourceState[] state = new SourceState[1];
        ExtractionOutcome<AnalysisSummary> sysfs = AndroidBtfConversions.scanFromSysfsVmlinux(
                request, fileSource(live, real), BtfTarget.AARCH64_LE, record -> {
                    real.sample();
                    if (record instanceof KernelRecord.SourceEnd end) state[0] = end.state();
                });
        assertTrue(sysfs instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, state[0]);
        assertEquals(1, real.opens.get());
        assertEquals(1, real.closes.get());

        byte[] btf = new byte[45];
        ByteBuffer.wrap(btf).order(ByteOrder.LITTLE_ENDIAN)
                .putShort((short) 0xeb9f).put((byte) 1).put((byte) 0)
                .putInt(24).putInt(0).putInt(16).putInt(16).putInt(5)
                .putInt(1).putInt(1 << 24).putInt(4).putInt(32);
        btf[41] = 'i'; btf[42] = 'n'; btf[43] = 't';
        byte[] image = new byte[128 + btf.length];
        ByteBuffer.wrap(image).put(56, (byte) 'A').put(57, (byte) 'R')
                .put(58, (byte) 'M').put(59, (byte) 'd');
        System.arraycopy(btf, 0, image, 128, btf.length);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(encoded)) { zip.write(image); }
        byte[] gzip = encoded.toByteArray();
        Measurements compressed = new Measurements();
        AnalysisRequest small = AnalysisRequest.of(FactQuery.typeSize("int", POLICY));
        final SourceState[] compressedState = new SourceState[1];
        ExtractionOutcome<AnalysisSummary> result = AndroidBtfConversions.scanFromArm64Image(
                small, () -> {
                    compressed.opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        @Override public long size() { return gzip.length; }
                        @Override public ByteChunk readFully(long offset, int length) {
                            compressed.read(length);
                            return ByteChunk.copyOf(ByteBuffer.wrap(gzip, (int) offset, length)
                                    .asReadOnlyBuffer());
                        }
                        @Override public void close() { compressed.closes.incrementAndGet(); }
                    };
                }, BtfTarget.AARCH64_LE, record -> {
                    compressed.sample();
                    if (record instanceof KernelRecord.SourceEnd end) compressedState[0] = end.state();
                });
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, compressedState[0]);
        assertEquals(1, compressed.opens.get());
        assertEquals(1, compressed.closes.get());
        assertTrue(compressed.maxRead > 0 && compressed.maxRead <= ByteChunk.MAX_BYTES);
        System.out.println("KSE_E2A_AVD heap_high_water=" + compressed.heapHighWater
                + " native_high_water=" + compressed.nativeHighWater
                + " max_read=" + compressed.maxRead);
    }

    @Test public void gzipImageBeyondOld128MiBLimitCompletesOnArm64Art() throws Exception {
        byte[] btf = new byte[45];
        try (ArtifactSource.ReadLease fixture = virtualBtf(1, 5, new Measurements()).openRead()) {
            fixture.readFully(0, btf.length).asReadOnlyBuffer().get(btf);
        }
        byte[] image = new byte[128 + btf.length];
        image[56] = 'A'; image[57] = 'R'; image[58] = 'M'; image[59] = 'd';
        System.arraycopy(btf, 0, image, 128, btf.length);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(encoded)) {
            zip.write(image);
            byte[] zeros = new byte[65_536];
            for (int i = 0; i < 2_048; i++) zip.write(zeros);
        }
        byte[] gzip = encoded.toByteArray();
        String fixtureDigest = sha256(gzip);
        runStart("image-gzip-large", fixtureDigest, "image-type-size-int-v1");
        Measurements measure = new Measurements();
        final KernelRecord.SourceEnd[] sourceEnd = new KernelRecord.SourceEnd[1];
        final KernelRecord.FactEnd[] factEnd = new KernelRecord.FactEnd[1];
        final KernelRecord.ScalarCandidate[] candidate = new KernelRecord.ScalarCandidate[1];
        final ProviderTerminalState[] providerEnd = new ProviderTerminalState[1];
        AnalysisRequest request = AnalysisRequest.of(FactQuery.typeSize("int", POLICY));
        ExtractionOutcome<AnalysisSummary> result = AndroidBtfConversions.scanFromArm64Image(
                request, () -> {
                    measure.opens.incrementAndGet();
                    return new ArtifactSource.ReadLease() {
                        @Override public long size() { return gzip.length; }
                        @Override public ByteChunk readFully(long offset, int length) {
                            measure.read(length);
                            return ByteChunk.copyOf(ByteBuffer.wrap(gzip, (int) offset, length)
                                    .asReadOnlyBuffer());
                        }
                        @Override public void close() { measure.closes.incrementAndGet(); }
                    };
                }, BtfTarget.AARCH64_LE, record -> {
                    if (record instanceof KernelRecord.SourceEnd end) {
                        sourceEnd[0] = end;
                        measure.mark("conversion-complete-source-end");
                    } else measure.mark(record.getClass().getSimpleName());
                    if (record instanceof KernelRecord.FactEnd end) factEnd[0] = end;
                    if (record instanceof KernelRecord.ScalarCandidate found) candidate[0] = found;
                    if (record instanceof KernelRecord.ProviderEnd end) providerEnd[0] = end.terminal();
                });
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, sourceEnd[0].state());
        assertTrue(factEnd[0] instanceof KernelRecord.FactEnd.Value);
        assertEquals(ProviderTerminalState.COMPLETED, providerEnd[0]);
        assertTrue(candidate[0] != null);
        assertEquals(4L, ((FactValue.OffsetValue) candidate[0].value()).value().toBits());
        assertTrue(sourceEnd[0].conversionSteps().get(0).outputByteCount().toBits()
                > 134_217_728L);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        assertTrue(measure.maxRead > 0 && measure.maxRead <= ByteChunk.MAX_BYTES);
        logProducer(((ExtractionOutcome.Completed<AnalysisSummary>) result).report().producer());
        System.out.println("KSE_E2A_AVD_LARGE heap_high_water=" + measure.heapHighWater
                + " native_high_water=" + measure.nativeHighWater
                + " max_read=" + measure.maxRead);
        runEnd("image-gzip-large", measure);
    }

    @Test public void smallGzipImageTargetOnArm64Art() throws Exception {
        byte[] btf = new byte[45];
        try (ArtifactSource.ReadLease fixture = virtualBtf(1, 5, new Measurements(true)).openRead()) {
            fixture.readFully(0, btf.length).asReadOnlyBuffer().get(btf);
        }
        byte[] image = new byte[128 + btf.length];
        image[56] = 'A'; image[57] = 'R'; image[58] = 'M'; image[59] = 'd';
        System.arraycopy(btf, 0, image, 128, btf.length);
        ByteArrayOutputStream encoded = new ByteArrayOutputStream();
        try (GZIPOutputStream zip = new GZIPOutputStream(encoded)) { zip.write(image); }
        byte[] gzip = encoded.toByteArray();
        String fixtureDigest = sha256(gzip);
        runStart("image-gzip-small", fixtureDigest, "image-type-size-int-v1");
        Measurements measure = new Measurements();
        final SourceState[] source = {null};
        final KernelRecord.FactEnd[] fact = {null};
        final KernelRecord.ScalarCandidate[] candidate = {null};
        final ProviderTerminalState[] provider = {null};
        AnalysisRequest request = AnalysisRequest.of(FactQuery.typeSize("int", POLICY));
        ExtractionOutcome<AnalysisSummary> outcome = AndroidBtfConversions.scanFromArm64Image(
                request, () -> gzipSource(gzip, measure), BtfTarget.AARCH64_LE, record -> {
                    measure.mark(record.getClass().getSimpleName());
                    if (record instanceof KernelRecord.SourceEnd end) source[0] = end.state();
                    if (record instanceof KernelRecord.FactEnd end) fact[0] = end;
                    if (record instanceof KernelRecord.ScalarCandidate found) candidate[0] = found;
                    if (record instanceof KernelRecord.ProviderEnd end) provider[0] = end.terminal();
                });
        assertTrue(outcome instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, source[0]);
        assertTrue(fact[0] instanceof KernelRecord.FactEnd.Value);
        assertEquals(ProviderTerminalState.COMPLETED, provider[0]);
        assertEquals(4L, ((FactValue.OffsetValue) candidate[0].value()).value().toBits());
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        logProducer(((ExtractionOutcome.Completed<AnalysisSummary>) outcome).report().producer());
        runEnd("image-gzip-small", measure);
    }

    private static ArtifactSource.ReadLease gzipSource(byte[] gzip, Measurements measure) {
        measure.opens.incrementAndGet();
        return new ArtifactSource.ReadLease() {
            @Override public long size() { return gzip.length; }
            @Override public ByteChunk readFully(long offset, int length) {
                measure.read(length);
                return ByteChunk.copyOf(ByteBuffer.wrap(gzip, (int) offset, length).asReadOnlyBuffer());
            }
            @Override public void close() { measure.closes.incrementAndGet(); }
        };
    }

    @Test public void sysfsBtfBeyondOld128MiBMaterialLimitCompletesOnArm64Art() {
        Measurements measure = new Measurements();
        AnalysisRequest request = AnalysisRequest.of(FactQuery.typeSize("absent", POLICY));
        final SourceState[] state = new SourceState[1];
        ExtractionOutcome<AnalysisSummary> result = AndroidBtfConversions.scanFromSysfsVmlinux(
                request, virtualBtf(1, 129 * 1024 * 1024, measure),
                BtfTarget.AARCH64_LE, record -> {
                    measure.sample();
                    if (record instanceof KernelRecord.SourceEnd end) state[0] = end.state();
                });
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, state[0]);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        assertTrue(measure.maxRead > 0 && measure.maxRead <= ByteChunk.MAX_BYTES);
        System.out.println("KSE_E2A_AVD_LARGE_BTF heap_high_water=" + measure.heapHighWater
                + " native_high_water=" + measure.nativeHighWater
                + " max_read=" + measure.maxRead);
    }

    private static void assertInternalCacheBound(int typeCount, int stringBytes) {
        Measurements measure = new Measurements();
        BtfScanMetrics metrics = new BtfScanMetrics();
        AnalysisRequest request = AnalysisRequest.of(FactQuery.typeSize("absent", POLICY));
        ExtractionOutcome<AnalysisSummary> result = BtfScanCoordinator.INSTANCE.scan(request,
                new BtfInput.Raw(virtualBtf(typeCount, stringBytes, measure), BtfTarget.AARCH64_LE),
                record -> measure.sample(), metrics);
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        assertTrue(metrics.getMaxCachedBytes() > 0
                && metrics.getMaxCachedBytes() <= ByteChunk.MAX_BYTES);
        assertEquals(3, metrics.getCompleteTypePasses());
        System.out.println("KSE_E1_AVD_INTERNAL cached_bytes=" + metrics.getMaxCachedBytes()
                + " checkpoint_pages=" + metrics.getMaxCheckpointPages()
                + " type_passes=" + metrics.getCompleteTypePasses());
    }

    private static ExtractionOutcome<AnalysisSummary> scanPreparedRaw(AnalysisRequest request,
            ArtifactSource source, KernelRecordSink sink) throws Exception {
        PreparationOutcome prepared = KernelResources.prepare(KernelSource.rawBtf(source,
                BtfTarget.AARCH64_LE));
        assertTrue(prepared instanceof PreparationOutcome.Ready);
        PreparedResources owner = ((PreparationOutcome.Ready) prepared).resources();
        try {
            BtfTable table = (BtfTable) owner.resources().get(0);
            return KernelExtractors.btf().scan(request, table, sink);
        } finally {
            owner.close();
        }
    }

    private static void scan(ArtifactSource source, String typeName, Measurements measure,
            boolean expectValue) throws Exception {
        AnalysisRequest request = AnalysisRequest.of(FactQuery.typeSize(typeName, POLICY));
        final KernelRecord.FactEnd[] fact = new KernelRecord.FactEnd[1];
        final SourceState[] state = new SourceState[1];
        PreparationOutcome preparation = KernelResources.prepare(KernelSource.rawBtf(
                source, BtfTarget.AARCH64_LE));
        assertTrue(preparation instanceof PreparationOutcome.Ready);
        PreparedResources owner = ((PreparationOutcome.Ready) preparation).resources();
        ExtractionOutcome<AnalysisSummary> result;
        try {
            BtfTable table = (BtfTable) owner.resources().get(0);
            result = KernelExtractors.btf().scan(request, table, record -> {
                    measure.sample();
                    if (record instanceof KernelRecord.SourceEnd end) state[0] = end.state();
                    if (record instanceof KernelRecord.FactEnd end) fact[0] = end;
                });
        } finally {
            owner.close();
        }
        measure.sample();
        assertTrue(result instanceof ExtractionOutcome.Completed<?>);
        assertEquals(SourceState.READY, state[0]);
        assertTrue(expectValue ? fact[0] instanceof KernelRecord.FactEnd.Value
                : fact[0] instanceof KernelRecord.FactEnd.Missing);
        assertEquals(1, measure.opens.get());
        assertEquals(1, measure.closes.get());
        assertTrue(measure.maxRead > 0 && measure.maxRead <= ByteChunk.MAX_BYTES);
        assertTrue(measure.heapHighWater > 0);
        assertTrue(measure.nativeHighWater > 0);
        System.out.println("KSE_E1_AVD heap_high_water=" + measure.heapHighWater
                + " native_high_water=" + measure.nativeHighWater
                + " max_read=" + measure.maxRead);
    }

    private record ProducerParity(DistributionKind distributionKind, String rootCoordinate,
            String version, String sourceCommit, SourceTreeState sourceTreeState) {}
    private record ProviderParity(ProviderKind kind, ProviderTerminalState terminal, StableCode reason,
            ProducerParity producer, List<ExtractionDiagnostic> diagnostics) {}
    private record SourceParity(ProviderParity provider, FactScope scope, SourceKind sourceKind,
            DetectedFormat detectedFormat, SourceState state, StableCode reason, UInt64 sourceByteCount) {}
    private record ContributionParity(ContributionRole role, ViewParity input, SourceParity source) {}
    private record ViewParity(ViewTerminal terminal, SourceParity root, SourceParity source,
            List<ViewProvenance.Conversion> steps, StableCode operation,
            List<ContributionParity> contributions) {}
    private record LocationParity(EvidenceLocation viewLocation, EvidenceLocation leafLocation,
            ViewParity provenance, SourceParity source) {}
    private record DependencyParity(FactQuery<?> query, CandidateParity candidate) {}
    private record SupportParity(FactQuery<?> query, FactValue value, EvidenceMethod method,
            LocationParity location, SourceParity source, Map<SupportParity, Integer> supports,
            DependencyParity dependency) {}
    private record EvidenceParity(String evidenceType, FactKind factKind, EvidenceMethod method,
            SourceParity source, LocationParity location, RecoveryStatus recoveryStatus,
            Map<SupportParity, Integer> supports) {}
    private record CandidateParity(FactValue value, VerificationLevel evidenceLevel,
            boolean policySatisfied, Map<EvidenceParity, Integer> evidence) {}
    private record FactAttemptParity(FactQuery<?> query, FactAttempt.State state, StableCode reason,
            ProviderKind providerKind, ProviderParity provider, SourceParity source, ViewParity provenance) {}
    private record SupportingFactParity(FactQuery<?> query, FactParity result) {}
    private record FactParity(FactState state, boolean complete, Map<CandidateParity, Integer> candidates,
            Map<FactAttemptParity, Integer> attempts, List<StableCode> diagnostics,
            Map<SupportingFactParity, Integer> supportingFacts) {}

    private static List<ProviderKind> orderedProviderKinds(List<ProviderAttempt> attempts) {
        ArrayList<ProviderKind> kinds = new ArrayList<>();
        for (ProviderAttempt attempt : attempts) kinds.add(attempt.kind());
        return sorted(kinds, Comparator.comparing(ProviderKind::name));
    }

    private static Map<ProviderParity, Integer> attemptParity(FactReport report) {
        ArrayList<ProviderParity> result = new ArrayList<>();
        for (ProviderAttempt attempt : report.attempts()) result.add(providerParity(attempt));
        return multiset(result);
    }

    private static Map<SourceParity, Integer> sourceParity(FactReport report) {
        ArrayList<SourceParity> result = new ArrayList<>();
        for (SourceAttempt source : report.sources()) result.add(sourceParity(source));
        return multiset(result);
    }

    private static ProviderParity providerParity(ProviderAttempt attempt) {
        ExtractorBuildIdentity producer = attempt.producer();
        return new ProviderParity(attempt.kind(), attempt.terminal(), attempt.reason(),
                new ProducerParity(producer.distributionKind(), producer.rootCoordinate(), producer.version(),
                        producer.sourceCommit(), producer.sourceTreeState()), attempt.diagnostics());
    }

    private static SourceParity sourceParity(SourceAttempt source) {
        return new SourceParity(providerParity(source.providerAttempt()), source.scope(), source.sourceKind(),
                source.detectedFormat(), source.state(), source.reason(), source.sourceByteCount());
    }

    private static ViewParity viewParity(ViewProvenance provenance) {
        if (provenance instanceof ViewProvenance.SingleSourcePath path)
            return new ViewParity(path.terminal(), sourceParity(path.root()), sourceParity(path.source()),
                    path.steps(), null, List.of());
        ViewProvenance.CompositeView composite = (ViewProvenance.CompositeView) provenance;
        ArrayList<ContributionParity> contributions = new ArrayList<>();
        for (ViewProvenance.Contribution contribution : composite.contributions())
            contributions.add(new ContributionParity(contribution.role(), viewParity(contribution.inputProvenance()),
                    contribution.source().map(RawBtfScanInstrumentedTest::sourceParity).orElse(null)));
        return new ViewParity(composite.terminal(), null, null, List.of(), composite.operation(), contributions);
    }

    private static LocationParity locationParity(EvidenceLocation location) {
        if (location instanceof EvidenceLocation.ViewAndLeaf view)
            return new LocationParity(view.viewLocation(), view.leafLocation(), viewParity(view.provenance()),
                    sourceParity(view.source()));
        return new LocationParity(location, location, null, null);
    }

    private static Map<EvidenceParity, Integer> evidenceParity(List<FactEvidence> evidence) {
        ArrayList<EvidenceParity> result = new ArrayList<>();
        for (FactEvidence item : evidence) {
            if (item instanceof CandidateEvidence candidate) {
                ArrayList<SupportParity> supports = new ArrayList<>();
                for (SupportObservation support : candidate.supports()) supports.add(supportParity(support));
                result.add(new EvidenceParity("CANDIDATE", candidate.factKind(), candidate.method(),
                        sourceParity(candidate.source()), locationParity(candidate.location()), null,
                        multiset(supports)));
            } else if (item instanceof RecoveryEvidence recovery) {
                result.add(new EvidenceParity("RECOVERY", null, recovery.method(),
                        sourceParity(recovery.source()), locationParity(recovery.location()), recovery.status(),
                        Map.of()));
            } else {
                throw new AssertionError("Unhandled fact evidence type: " + item.getClass().getName());
            }
        }
        return multiset(result);
    }

    private static SupportParity supportParity(SupportObservation support) {
        DependencyParity dependency = support.dependencyLink().map(link ->
                new DependencyParity(link.query(), candidateParity(link.candidate()))).orElse(null);
        return new SupportParity(support.query(), support.value(), support.method(),
                locationParity(support.location()), support.source().map(
                        RawBtfScanInstrumentedTest::sourceParity).orElse(null),
                multiset(support.supports().stream()
                        .map(RawBtfScanInstrumentedTest::supportParity)
                        .collect(Collectors.toList())), dependency);
    }

    private static CandidateParity candidateParity(ValueCandidate<?> candidate) {
        return new CandidateParity(candidate.value(), candidate.evidenceLevel(), candidate.policySatisfied(),
                evidenceParity(candidate.evidence()));
    }

    private static FactAttemptParity factAttemptParity(FactAttempt attempt) {
        if (attempt instanceof FactAttempt.FromProvider fromProvider)
            return new FactAttemptParity(attempt.query(), attempt.state(), attempt.reason(),
                    fromProvider.provider().kind(), providerParity(fromProvider.provider()), null, null);
        if (attempt instanceof FactAttempt.FromSource fromSource)
            return new FactAttemptParity(attempt.query(), attempt.state(), attempt.reason(),
                    fromSource.source().providerAttempt().kind(), null, sourceParity(fromSource.source()),
                    fromSource.viewProvenance().map(RawBtfScanInstrumentedTest::viewParity).orElse(null));
        return new FactAttemptParity(attempt.query(), attempt.state(), attempt.reason(), null, null, null, null);
    }

    private static FactParity factParity(FactResult<?> result) {
        ArrayList<CandidateParity> candidates = new ArrayList<>();
        for (ValueCandidate<?> candidate : result.candidates()) candidates.add(candidateParity(candidate));
        ArrayList<FactAttemptParity> attempts = new ArrayList<>();
        for (FactAttempt attempt : result.attempts()) attempts.add(factAttemptParity(attempt));
        Map<SupportingFactParity, Integer> supporting = multiset(result.supportingFacts().stream()
                .map(item -> new SupportingFactParity(item.query(), factParity(item.result())))
                .collect(Collectors.toList()));
        return new FactParity(result.state(), result.complete(), multiset(candidates), multiset(attempts),
                result.diagnostics(), supporting);
    }

    private static <T> Map<T, Integer> multiset(Iterable<T> values) {
        HashMap<T, Integer> counts = new HashMap<>();
        for (T value : values) counts.merge(value, 1, Integer::sum);
        return Map.copyOf(counts);
    }

    private static <T> List<T> sorted(List<T> values, Comparator<? super T> comparator) {
        ArrayList<T> result = new ArrayList<>(values);
        result.sort(comparator);
        return List.copyOf(result);
    }

    private static ArtifactSource fileSource(File path, Measurements measure) {
        return () -> {
            RandomAccessFile file = new RandomAccessFile(path, "r");
            measure.opens.incrementAndGet();
            measure.mark("lease-open");
            long size = file.length();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteChunk readFully(long offset, int length) throws java.io.IOException {
                    byte[] bytes = new byte[length];
                    file.seek(offset);
                    file.readFully(bytes);
                    measure.read(length);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() throws java.io.IOException {
                    measure.closes.incrementAndGet();
                    measure.mark("lease-close");
                    file.close();
                }
            };
        };
    }

    private static ArtifactSource virtualBtf(int typeCount, int stringBytes, Measurements measure) {
        return virtualBtf(typeCount, stringBytes, measure, false);
    }

    private static ArtifactSource virtualBtf(int typeCount, int stringBytes, Measurements measure,
            boolean targetAtTail) {
        long typeLength = (long) typeCount * 16;
        long size = 24 + typeLength + stringBytes;
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putShort((short) 0xeb9f).put((byte) 1).put((byte) 0);
        header.putInt(24).putInt(0).putInt((int) typeLength)
                .putInt((int) typeLength).putInt(stringBytes);
        byte[] type = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(1).putInt(1 << 24).putInt(4).putInt(32).array();
        byte[] tailType = ByteBuffer.allocate(16).order(ByteOrder.LITTLE_ENDIAN)
                .putInt(typeCount == 1 ? stringBytes - 7 : 4)
                .putInt(1 << 24).putInt(4).putInt(32).array();
        byte[] string = new byte[] { 'i', 'n', 't', 0 };
        return () -> {
            measure.opens.incrementAndGet();
            return new ArtifactSource.ReadLease() {
                @Override public long size() { return size; }
                @Override public ByteChunk readFully(long offset, int length) {
                    byte[] bytes = new byte[length];
                    for (int index = 0; index < length; index++) {
                        long at = offset + index;
                        if (at < 24) bytes[index] = header.array()[(int) at];
                        else if (at < 24 + typeLength) {
                            long typeAt = (at - 24) % 16;
                            long recordOrdinal = (at - 24) / 16;
                            byte[] record = targetAtTail && recordOrdinal == typeCount - 1
                                    ? tailType : type;
                            bytes[index] = record[(int) typeAt];
                        }
                        else if (at >= 24 + typeLength && at < 24 + typeLength + stringBytes) {
                            long stringAt = at - 24 - typeLength;
                            if (targetAtTail && typeCount == 1 && stringAt >= stringBytes - 7)
                                bytes[index] = new byte[] {'t','a','r','g','e','t',0}[(int) (stringAt - (stringBytes - 7))];
                            else if (targetAtTail && typeCount > 1 && stringAt >= 4 && stringAt <= 10)
                                bytes[index] = new byte[] {'t','a','r','g','e','t',0}[(int) (stringAt - 4)];
                            else if (!targetAtTail && stringAt >= 1 && stringAt <= 4)
                                bytes[index] = string[(int) (stringAt - 1)];
                        }
                    }
                    measure.read(length);
                    return ByteChunk.copyOf(ByteBuffer.wrap(bytes).asReadOnlyBuffer());
                }
                @Override public void close() { measure.closes.incrementAndGet(); }
            };
        };
    }
}
