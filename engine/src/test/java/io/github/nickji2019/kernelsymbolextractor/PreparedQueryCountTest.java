/*
 * Measures prepared invocation work with a child JVM query counter.
 */

package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.TestSources;

import com.sun.jdi.VirtualMachine;
import com.sun.jdi.event.MethodEntryEvent;
import com.sun.jdi.event.VMDisconnectEvent;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

/** Count method entries on synthetic data only. Each interval ends at a child marker. */
final class PreparedQueryCountTest {
    private static final String ROOT = PreparedQueryCountTest.class.getPackageName() + ".";
    private static final String INDEX = ROOT + "internal.provider.btf.BtfIndex";
    private static final String GRAPH = ROOT + "internal.session.FactDependencyGraph";

    /** Reads the observed query count from the virtual machine. */
    private static List<String> observe(VirtualMachine vm) throws InterruptedException {
        for (var type :
                List.of(
                        Workload.class.getName(),
                        INDEX,
                        INDEX + "$Companion",
                        CandidateEvidence.class.getName(),
                        GRAPH)) {
            var request = vm.eventRequestManager().createMethodEntryRequest();
            request.addClassFilter(type);
            request.enable();
        }
        var counts = new ArrayList<String>();
        int parses = 0, matches = 0, evidence = 0, projections = 0;
        while (true) {
            var events = vm.eventQueue().remove(30_000);
            assertNotNull(events, "timed out waiting for child events");
            for (var event : events) {
                if (event instanceof VMDisconnectEvent) return counts;
                if (!(event instanceof MethodEntryEvent entry)) continue;
                var method = entry.method();
                var type = method.declaringType().name();
                var name = method.name();
                if (type.equals(INDEX + "$Companion")
                        && name.equals("parse")
                        && method.argumentTypeNames().get(0).endsWith(".BtfByteReader")) parses++;
                if (type.equals(INDEX) && name.equals("typeSizesTo")) matches++;
                if (type.equals(CandidateEvidence.class.getName())
                        && method.isConstructor()
                        && method.argumentTypeNames().size()
                                == CandidateEvidence.class.getRecordComponents().length) evidence++;
                if (type.equals(GRAPH) && name.equals("mergeNode")) projections++;
                if (type.equals(Workload.class.getName())
                        && (name.equals("prepared") || name.equals("analyzed"))) {
                    counts.add(
                            name
                                    + " "
                                    + parses
                                    + " "
                                    + matches
                                    + " "
                                    + evidence
                                    + " "
                                    + projections);
                    parses = matches = evidence = projections = 0;
                }
            }
            events.resume();
        }
    }

    /** Checks the amount of work performed by prepared and analyzed invocations. */
    @Test
    void countWorkPerPreparedInvocation() throws Exception {
        var counts = ObservedJvm.run(Workload.class, PreparedQueryCountTest::observe);
        System.out.println("phase parse match evidence projection " + counts);
        assertEquals(
                List.of(
                        "prepared 0 0 0 0",
                        "analyzed 1 1 1 1",
                        "prepared 0 0 0 0",
                        "analyzed 1 2 2 2",
                        "prepared 0 0 0 0",
                        "analyzed 1 2 2 2",
                        "prepared 0 0 0 0",
                        "analyzed 1 2 2 2",
                        "prepared 0 0 0 0",
                        "analyzed 1 2 1 2",
                        "prepared 0 0 0 0",
                        "analyzed 1 1 1 1",
                        "analyzed 1 1 1 1"),
                counts);
    }

    /** Provides child-JVM workloads for prepared query-count measurements. */
    public static final class Workload {
        /** Runs repeated prepared calls for the query-count workload. */
        private static void prepared() {}

        /** Runs analyzer calls for the query-count workload. */
        private static void analyzed() {}

        /** Selects and runs the requested query-count workload mode. */
        public static void main(String[] args) throws Exception {
            var one = FactQuery.typeSize("foo");
            var two =
                    FactQuery.typeSize("foo", new VerificationPolicy.RequireIndependentFamilies(2));
            run(AnalysisRequest.of(one));
            run(AnalysisRequest.of(one, two));
            run(AnalysisRequest.of(two, one));
            run(AnalysisRequest.of(one, FactQuery.typeSize("int")));
            run(AnalysisRequest.of(one, FactQuery.typeSize("absent")));
            run(AnalysisRequest.of(one), AnalysisRequest.of(two));
        }

        /** Executes each supplied request through the workload providers. */
        private static void run(AnalysisRequest... requests) throws Exception {
            var opens = new AtomicInteger();
            var closes = new AtomicInteger();
            var source =
                    PreparedAnalyzerContractTest.countedBytes(
                            PreparedAnalyzerContractTest.tinyFooBtf(), opens, closes);
            var preparation =
                    KernelResources.prepare(TestSources.rawBtf(source, BtfTarget.AARCH64_LE));
            if (!(preparation instanceof PreparationOutcome.Ready ready))
                throw new AssertionError(preparation);
            var reports = new ArrayList<CombinedFactReport>();
            try (var owner = ready.resources()) {
                if (opens.get() != 1)
                    throw new AssertionError("expected one open during preparation");
                prepared();
                for (var request : requests) {
                    var outcome =
                            KernelExtractors.analyzer().analyzePrepared(request, owner.resources());
                    if (!(outcome
                            instanceof ExtractionOutcome.Completed<CombinedFactReport> completed))
                        throw new AssertionError(outcome);
                    reports.add(completed.report());
                    analyzed();
                }
            }
            if (opens.get() != 1 || closes.get() != 1)
                throw new AssertionError("unbalanced source");
            for (int i = 0; i < requests.length; i++) {
                var report = reports.get(i);
                if (!report.request().equals(requests[i]) || report.sources().size() != 1)
                    throw new AssertionError("request or provenance changed");
                for (var raw : requests[i].queries()) {
                    var query = (FactQuery.TypeSize) raw;
                    var result = report.result(query);
                    if (query.typeName().equals("absent")) {
                        if (result.state() != FactState.NO_CANDIDATE
                                || !result.complete()
                                || result.usable()
                                || !result.candidates().isEmpty()) throw new AssertionError(query);
                        continue;
                    }
                    boolean usable =
                            query.verification()
                                    .equals(new VerificationPolicy.RequireIndependentFamilies(1));
                    if (!result.complete()
                            || result.state() != FactState.VALUE
                            || result.usable() != usable
                            || result.candidates().size() != 1) throw new AssertionError(query);
                    var candidate = result.candidates().get(0);
                    if (candidate.value().value().toBits()
                                    != (query.typeName().equals("foo") ? 16 : 4)
                            || candidate.policySatisfied() != usable
                            || candidate.evidence().size() != 1
                            || candidate.evidence().get(0).source() != report.sources().get(0))
                        throw new AssertionError("unexpected candidate for " + query);
                }
            }
        }
    }
}
