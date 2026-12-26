/*
 * Tests cancellation and ordering guarantees for typed fact merges.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import com.sun.jdi.Bootstrap;
import com.sun.jdi.VirtualMachine;
import com.sun.jdi.connect.Connector;
import com.sun.jdi.connect.LaunchingConnector;
import com.sun.jdi.event.*;
import com.sun.jdi.request.ClassPrepareRequest;
import com.sun.jdi.request.MethodEntryRequest;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.*;

/** Checks typed merge limits, interruption checkpoints, and preservation of ordered results. */
final class TypedMergeCancellationTest {
    private static final ExtractorBuildIdentity PRODUCER =
            new ExtractorBuildIdentity(
                    DistributionKind.LOCAL,
                    "test:extractor",
                    "0.1.0",
                    null,
                    SourceTreeState.UNKNOWN);

    /** Builds the child JVM classpath used to run deterministic merge debuggees. */
    private static String childClasspath() throws Exception {
        return List.of(
                        TypedMergeCancellationDebuggee.class,
                        KernelExtractors.class,
                        AnalysisRequestAdapter.class,
                        Class.forName("kotlin.Unit"))
                .stream()
                .map(type -> type.getProtectionDomain().getCodeSource().getLocation())
                .map(
                        location -> {
                            try {
                                return java.nio.file.Path.of(location.toURI()).toString();
                            } catch (Exception failure) {
                                throw new IllegalStateException(failure);
                            }
                        })
                .distinct()
                .collect(Collectors.joining(java.io.File.pathSeparator));
    }

    /** Quotes a value for safe inclusion in a child-process argument. */
    private static String quote(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
    }

    /** Creates an analysis request and provider report containing the requested number of facts. */
    private static Fixture fixture(int count) {
        List<FactQuery<?>> queries = new ArrayList<>(count);
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        for (int index = 0; index < count; index++) {
            String type = "type" + index;
            queries.add(FactQuery.memberOffset(type, List.of("member"), policy));
        }
        AnalysisRequest request = new AnalysisRequest(queries);
        ProviderFactReport report =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        query -> {
                            int index = request.queries().indexOf(query);
                            return new FactValue.OffsetValue(
                                    UInt64.fromBits(index + 1L), OffsetBase.STRUCT_MEMBER);
                        });
        return new Fixture(request, report);
    }

    /** Verifies public merge rejects determined null inputs with the expected validation result. */
    @Test
    void publicMergeRejectsDeterminedNullInputs() {
        Fixture fixture = fixture(1);
        Thread.currentThread().interrupt();
        try {
            assertInstanceOf(ExtractionOutcome.Rejected.class, KernelExtractors.merge(null, null));
            assertInstanceOf(
                    ExtractionOutcome.Rejected.class, KernelExtractors.merge(null, List.of()));
            assertInstanceOf(
                    ExtractionOutcome.Rejected.class,
                    KernelExtractors.merge(null, List.of(fixture.report())));
            // Empty supplied evidence is now a valid target projection, hence cancellation applies.
            assertInstanceOf(
                    ExtractionOutcome.Cancelled.class,
                    KernelExtractors.merge(fixture.request(), List.of()));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    /**
     * Verifies a pre-interrupted oversized request is cancelled without returning a partial report.
     */
    @Test
    void publicMergeCancelsPreinterruptedOldLimitPlusOneRequestWithoutPartialReport() {
        Fixture fixture = fixture(1_025);
        Thread.currentThread().interrupt();
        try {
            ExtractionOutcome<CombinedFactReport> outcome =
                    KernelExtractors.merge(fixture.request(), List.of(fixture.report()));
            assertInstanceOf(ExtractionOutcome.Cancelled.class, outcome);
            assertEquals(
                    CancellationReason.CALLER_REQUEST,
                    ((ExtractionOutcome.Cancelled<?>) outcome).reason());
            assertTrue(
                    Thread.currentThread().isInterrupted(),
                    "merge must preserve its interrupt flag");
        } finally {
            Thread.interrupted();
        }
        assertInstanceOf(
                ExtractionOutcome.Completed.class,
                KernelExtractors.merge(fixture.request(), List.of(fixture.report())));
    }

    /** Verifies the interruptible adapter cancels at a deterministic query checkpoint. */
    @Test
    void interruptibleAdapterCancelsAtDeterministicQueryCheckpoint() {
        Fixture fixture = fixture(1_025);
        AtomicInteger visited = new AtomicInteger();
        try {
            assertThrows(
                    java.util.concurrent.CancellationException.class,
                    () ->
                            AnalysisRequestAdapter.toLegacyInterruptibly(
                                    fixture.request(),
                                    () -> {
                                        if (visited.incrementAndGet() == 2)
                                            Thread.currentThread().interrupt();
                                    }));
            assertEquals(2, visited.get());
            assertTrue(
                    Thread.currentThread().isInterrupted(),
                    "adapter must preserve the interrupt flag");
        } finally {
            Thread.interrupted();
        }
        assertEquals(
                1_025,
                AnalysisRequestAdapter.toLegacyInterruptibly(fixture.request()).facts().size());
    }

    /**
     * Verifies a JDI event interrupting typed merge produces cancellation at the merge checkpoint.
     */
    @Test
    void publicMergeCancelsAtTypedMergeCheckpointThroughJdiEvent() throws Exception {
        LaunchingConnector connector = Bootstrap.virtualMachineManager().defaultConnector();
        Map<String, Connector.Argument> arguments = connector.defaultArguments();
        arguments.get("main").setValue(TypedMergeCancellationDebuggee.class.getName());
        arguments.get("options").setValue("--add-modules=jdk.jdi -cp " + quote(childClasspath()));

        VirtualMachine vm = connector.launch(arguments);
        Process process = vm.process();
        StringBuilder output = new StringBuilder();
        Thread capture =
                new Thread(
                        () -> {
                            try (var reader = process.inputReader()) {
                                String line;
                                while ((line = reader.readLine()) != null)
                                    synchronized (output) {
                                        output.append(line).append('\n');
                                    }
                            } catch (Exception ignored) {
                                // The assertion below reports the child output or process timeout.
                            }
                        });
        capture.setDaemon(true);
        capture.start();
        boolean interruptedAtSecondQuery = false;
        int checkpointEntries = 0;
        long workerThreadId = -1;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(20);
        try {
            ClassPrepareRequest prepare = vm.eventRequestManager().createClassPrepareRequest();
            prepare.addClassFilter(
                    "io.github.nickji2019.kernelsymbolextractor.internal.reconcile.FactTargetProjection");
            prepare.setSuspendPolicy(ClassPrepareRequest.SUSPEND_ALL);
            prepare.enable();
            vm.resume();
            while (!interruptedAtSecondQuery) {
                long remaining = deadline - System.nanoTime();
                assertTrue(
                        remaining > 0,
                        "timed out waiting for typed merge cancellation; child output=" + output);
                EventSet events =
                        vm.eventQueue()
                                .remove(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
                assertNotNull(
                        events,
                        "timed out waiting for typed merge cancellation; child output=" + output);
                try {
                    for (Event event : events) {
                        if (event instanceof ClassPrepareEvent prepared) {
                            MethodEntryRequest entry =
                                    vm.eventRequestManager().createMethodEntryRequest();
                            entry.addClassFilter(prepared.referenceType());
                            entry.setSuspendPolicy(MethodEntryRequest.SUSPEND_EVENT_THREAD);
                            entry.enable();
                        } else if (event instanceof MethodEntryEvent entered
                                && entered.method().name().equals("checkMergeInterrupted")) {
                            if (!entered.thread().name().equals("e4a-merge-worker")) continue;
                            checkpointEntries++;
                            if (workerThreadId == -1) workerThreadId = entered.thread().uniqueID();
                            assertEquals(
                                    workerThreadId,
                                    entered.thread().uniqueID(),
                                    "all typed merge checkpoints must belong to the same worker");
                            if (checkpointEntries == 3) {
                                entered.thread().interrupt();
                                event.request().disable();
                                interruptedAtSecondQuery = true;
                            }
                        } else if (event instanceof VMDeathEvent
                                || event instanceof VMDisconnectEvent) {
                            fail(
                                    "debuggee exited before the second-query checkpoint; child output="
                                            + output);
                        }
                    }
                } finally {
                    events.resume();
                }
            }

            assertTrue(
                    process.waitFor(20, TimeUnit.SECONDS),
                    "debuggee did not exit; output=" + output);
            capture.join(TimeUnit.SECONDS.toMillis(2));
            assertEquals(0, process.exitValue(), "debuggee failed; output=" + output);
            String actual;
            synchronized (output) {
                actual = output.toString();
            }
            assertTrue(actual.contains("RESULT_CANCELLED=true"), actual);
            assertTrue(actual.contains("RESULT_INTERRUPT=true"), actual);
            assertTrue(actual.contains("RESULT_HAS_REPORT=false"), actual);
            assertTrue(actual.contains("RETRY_COMPLETED=true"), actual);
            assertTrue(actual.contains("RETRY_FACT_COUNT=1025"), actual);
            assertEquals(
                    3,
                    checkpointEntries,
                    "interrupt must target the pre-aggregation typed merge checkpoint");
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            try {
                vm.dispose();
            } catch (RuntimeException ignored) {
            }
            capture.join(TimeUnit.SECONDS.toMillis(2));
        }
    }

    /** Verifies a JDI event interrupting a large typed-fact scan cancels the merge. */
    @Test
    void publicMergeCancelsDuringLargeTypedFactScanThroughJdiEvent() throws Exception {
        LaunchingConnector connector = Bootstrap.virtualMachineManager().defaultConnector();
        Map<String, Connector.Argument> arguments = connector.defaultArguments();
        arguments.get("main").setValue(StaticDataMergeCancellationDebuggee.class.getName());
        arguments.get("options").setValue("--add-modules=jdk.jdi -cp " + quote(childClasspath()));

        VirtualMachine vm = connector.launch(arguments);
        Process process = vm.process();
        StringBuilder output = new StringBuilder();
        Thread capture =
                new Thread(
                        () -> {
                            try (var reader = process.inputReader()) {
                                String line;
                                while ((line = reader.readLine()) != null)
                                    synchronized (output) {
                                        output.append(line).append('\n');
                                    }
                            } catch (Exception ignored) {
                                // The assertions below report child output or timeout.
                            }
                        });
        capture.setDaemon(true);
        capture.start();
        Thread errors =
                new Thread(
                        () -> {
                            try (var reader = process.errorReader()) {
                                String line;
                                while ((line = reader.readLine()) != null)
                                    synchronized (output) {
                                        output.append("STDERR: ").append(line).append('\n');
                                    }
                            } catch (Exception ignored) {
                                // The assertions below report child output or timeout.
                            }
                        });
        errors.setDaemon(true);
        errors.start();

        boolean interruptedInsideScan = false;
        long workerThreadId = -1;
        int scanCheckpointHits = 0;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
        try {
            ClassPrepareRequest prepare = vm.eventRequestManager().createClassPrepareRequest();
            prepare.addClassFilter(
                    "io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport");
            prepare.setSuspendPolicy(ClassPrepareRequest.SUSPEND_ALL);
            prepare.enable();
            vm.resume();
            while (!interruptedInsideScan) {
                long remaining = deadline - System.nanoTime();
                assertTrue(
                        remaining > 0,
                        "timed out waiting for typed fact scan checkpoint; child output=" + output);
                EventSet events =
                        vm.eventQueue()
                                .remove(Math.max(1, TimeUnit.NANOSECONDS.toMillis(remaining)));
                assertNotNull(
                        events,
                        "timed out waiting for typed fact scan checkpoint; child output=" + output);
                try {
                    for (Event event : events) {
                        if (event instanceof ClassPrepareEvent prepared) {
                            MethodEntryRequest entry =
                                    vm.eventRequestManager().createMethodEntryRequest();
                            entry.addClassFilter(prepared.referenceType());
                            entry.addThreadFilter(prepared.thread());
                            entry.setSuspendPolicy(MethodEntryRequest.SUSPEND_EVENT_THREAD);
                            entry.enable();
                        } else if (event instanceof MethodEntryEvent entered
                                && entered.method().name().equals("mergeOne")
                                && entered.thread().name().equals("e4a-static-merge-worker")) {
                            workerThreadId = entered.thread().uniqueID();
                            assertEquals("e4a-static-merge-worker", entered.thread().name());
                            assertEquals(workerThreadId, entered.thread().uniqueID());
                            scanCheckpointHits++;
                            if (scanCheckpointHits == 2) {
                                entered.thread().interrupt();
                                event.request().disable();
                                interruptedInsideScan = true;
                            }
                        } else if (event instanceof VMDeathEvent
                                || event instanceof VMDisconnectEvent) {
                            fail(
                                    "debuggee exited before the typed fact scan checkpoint; child output="
                                            + output);
                        }
                    }
                } finally {
                    events.resume();
                }
            }

            assertTrue(
                    process.waitFor(20, TimeUnit.SECONDS),
                    "debuggee did not exit; output=" + output);
            capture.join(TimeUnit.SECONDS.toMillis(2));
            assertEquals(0, process.exitValue(), "debuggee failed; output=" + output);
            String actual;
            synchronized (output) {
                actual = output.toString();
            }
            assertTrue(actual.contains("RESULT_CANCELLED=true"), actual);
            assertTrue(actual.contains("RESULT_INTERRUPT=true"), actual);
            assertTrue(actual.contains("RESULT_HAS_REPORT=false"), actual);
            assertTrue(actual.contains("OBSERVATION_COUNT=2048"), actual);
            assertTrue(actual.contains("FIXTURE_READY=true"), actual);
            assertTrue(actual.contains("RETRY_COMPLETED=true"), actual);
            assertTrue(actual.contains("RETRY_FACT_COUNT=2048"), actual);
            assertEquals(
                    2,
                    scanCheckpointHits,
                    "interrupt must target the second typed fact result checkpoint");
        } finally {
            if (process.isAlive()) process.destroyForcibly();
            try {
                vm.dispose();
            } catch (RuntimeException ignored) {
            }
            capture.join(TimeUnit.SECONDS.toMillis(2));
            errors.join(TimeUnit.SECONDS.toMillis(2));
        }
    }

    /**
     * Verifies public typed merge accepts one fact beyond the former limit and preserves value
     * order.
     */
    @Test
    void publicTypedMergeAcceptsOldFactLimitPlusOneWithOrderedValues() {
        int count = 1_025;
        List<FactQuery<?>> queries = new ArrayList<>(count);
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        for (int index = 0; index < count; index++) {
            String type = "type" + index;
            FactQuery.TypeSize query = FactQuery.typeSize(type, policy);
            queries.add(query);
        }
        AnalysisRequest request = new AnalysisRequest(queries);
        ProviderFactReport direct =
                EngineFactReportFixtures.report(
                        request,
                        PRODUCER,
                        ProviderKind.BTF,
                        SourceKind.RAW_BTF,
                        DetectedFormat.RAW_BTF,
                        query -> {
                            int index = request.queries().indexOf(query);
                            return new FactValue.OffsetValue(
                                    UInt64.fromBits(index + 1L), OffsetBase.TYPE_SIZE);
                        });

        ExtractionOutcome<CombinedFactReport> outcome =
                KernelExtractors.merge(request, List.of(direct));
        assertInstanceOf(ExtractionOutcome.Completed.class, outcome);
        CombinedFactReport report =
                ((ExtractionOutcome.Completed<CombinedFactReport>) outcome).report();
        assertEquals(count, report.request().queries().size());
        assertEquals("type0", ((FactQuery.TypeSize) report.request().queries().get(0)).typeName());
        assertEquals("type1", ((FactQuery.TypeSize) report.request().queries().get(1)).typeName());
        assertEquals("type2", ((FactQuery.TypeSize) report.request().queries().get(2)).typeName());
        FactResult<FactValue.OffsetValue> last =
                report.result((FactQuery.TypeSize) queries.get(count - 1));
        assertEquals(FactState.VALUE, last.state());
        assertEquals(UInt64.fromBits(count), last.candidates().get(0).value().value());
    }

    /** Groups the analysis request and provider report used by typed merge tests. */
    private record Fixture(AnalysisRequest request, ProviderFactReport report) {}
}
