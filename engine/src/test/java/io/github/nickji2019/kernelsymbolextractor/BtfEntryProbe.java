package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.io.*;
import java.lang.management.ManagementFactory;
import java.nio.file.*;
import java.util.*;

/** Test-only comparison of existing public BTF entries; every invocation writes its full output. */
public final class BtfEntryProbe {
    private static final com.sun.management.ThreadMXBean THREADS =
            (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();

    private static long[] start() {
        return new long[] {System.nanoTime(), THREADS.getCurrentThreadCpuTime(),
                THREADS.getThreadAllocatedBytes(Thread.currentThread().getId())};
    }

    private static void phase(String name, long[] start) {
        long wall = System.nanoTime() - start[0];
        long cpu = THREADS.getCurrentThreadCpuTime() - start[1];
        long allocated = THREADS.getThreadAllocatedBytes(Thread.currentThread().getId()) - start[2];
        System.out.printf(Locale.ROOT,
                "PHASE %s wallNs=%d threadCpuNs=%d threadAllocatedBytes=%d%n", name, wall, cpu, allocated);
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3 || !Set.of("report", "prepared", "direct").contains(args[0]))
            throw new IllegalArgumentException("report|prepared|direct input output [iterations]");
        String mode = args[0];
        Path input = Path.of(args[1]), output = Path.of(args[2]);
        int iterations = args.length == 4 ? Integer.parseInt(args[3]) : 1;
        if (iterations < 1) throw new IllegalArgumentException("iterations must be positive");
        var request = BtfProfileMain.request();
        PreparedResources owner = null;
        try {
            KernelResource resource = null;
            if (!mode.equals("direct")) {
                long[] begin = start();
                var prepared = KernelResources.prepare(KernelSource.androidBoot(input));
                if (!(prepared instanceof PreparationOutcome.Ready ready)) throw new AssertionError(prepared);
                owner = ready.resources();
                resource = owner.resources().stream().filter(Arm64Image.class::isInstance).findFirst().orElseThrow();
                phase("prepare", begin);
            }
            for (int iteration = 0; iteration < iterations; iteration++) {
                Path destination = iterations == 1 ? output : output.resolveSibling(output.getFileName() + "." + iteration);
                if (mode.equals("report")) {
                    long[] begin = start();
                    var outcome = KernelExtractors.btf().extract(request, resource);
                    phase("extract-" + iteration, begin);
                    if (!(outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> completed))
                        throw new AssertionError(outcome);
                    begin = start();
                    try (var writer = Files.newBufferedWriter(destination, StandardOpenOption.CREATE_NEW)) {
                        var report = completed.report();
                        writer.write("producer=" + report.producer() + "\n");
                        writer.write("attempts=" + report.attempts() + "\n");
                        writer.write("sources=" + report.sources() + "\n");
                        for (var query : request.queries()) {
                            writer.write("query=" + query + "\n");
                            writer.write("result=" + report.result(query) + "\n");
                        }
                    }
                    phase("report-output-" + iteration, begin);
                    System.out.println("terminal=" + completed.report().attempts());
                } else {
                    var counts = new TreeMap<String, Long>();
                    long[] begin = start();
                    ExtractionOutcome<AnalysisSummary> outcome;
                    try (var writer = Files.newBufferedWriter(destination, StandardOpenOption.CREATE_NEW)) {
                        KernelRecordSink sink = record -> {
                            counts.merge(record.getClass().getSimpleName(), 1L, Long::sum);
                            try { writer.write(record.toString()); writer.newLine(); }
                            catch (IOException failure) { throw new UncheckedIOException(failure); }
                        };
                        outcome = mode.equals("direct")
                                ? KernelBtfConversions.scan(request, KernelSource.androidBoot(input), BtfTarget.AARCH64_LE, sink)
                                : KernelExtractors.scan(request, new ProviderCall<>(KernelExtractors.btf(), resource), sink);
                    }
                    if (!(outcome instanceof ExtractionOutcome.Completed<?>)) throw new AssertionError(outcome);
                    phase(mode + "-and-output-" + iteration, begin);
                    System.out.println("terminal=" + outcome);
                    System.out.println("records=" + counts);
                }
            }
        } finally {
            if (owner != null) {
                long[] begin = start();
                owner.close();
                phase("close", begin);
            }
        }
        try (var remaining = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            if (remaining.findAny().isPresent()) throw new AssertionError("Scratch files remain");
        }
    }
}
