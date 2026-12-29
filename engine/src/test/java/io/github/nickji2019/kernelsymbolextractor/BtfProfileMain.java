package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.provider.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.internal.input.JdkSources;
import jdk.jfr.*;
import javax.management.ObjectName;
import java.io.*;
import java.lang.management.*;
import java.nio.ByteBuffer;
import java.nio.file.*;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/** Opt-in, test-only JFR/NMT diagnostic caller; not included in the published library. */
public final class BtfProfileMain {
    @Name("kse.BtfPhase") @Label("BTF diagnostic phase") @StackTrace(false)
    public static final class Phase extends Event {
        public String phase;
        public long rootReadCalls;
        public long rootReadBytes;
        public boolean completed;
    }

    private final Path output;
    private final AtomicLong rootCalls = new AtomicLong();
    private final AtomicLong rootBytes = new AtomicLong();
    private BtfProfileMain(Path output) { this.output = output; }

    public static void main(String[] args) throws Exception {
        if (args.length != 3 || !Set.of("extract", "scan").contains(args[0]))
            throw new IllegalArgumentException("extract|scan <input> <new-output-directory>");
        Path output = Path.of(args[2]);
        Files.createDirectories(output);
        if (Files.exists(output.resolve("profile.jfr")) || Files.exists(output.resolve("phases.tsv")))
            throw new IllegalArgumentException("profile output already exists");
        new BtfProfileMain(output).run(args[0], Path.of(args[1]));
    }

    private void run(String mode, Path input) throws Exception {
        var request = request();
        Files.writeString(output.resolve("identity.txt"), "mode=" + mode + "\njava="
                + System.getProperty("java.version") + "\ninputBytes=" + Files.size(input)
                + "\ninputSha256=" + sha(input) + "\nqueries=" + request.queries().size()
                + "\nallocation=JFR sampled weights, not exact object counts"
                + "\nreads=root source deliveries only; excludes decompressed scratch reads"
                + "\nheap=no forced GC; profiler overhead included\n");
        Files.writeString(output.resolve("phases.tsv"),
                "phase\theapUsed\theapCommitted\tnonHeapUsed\tdirectBytes\tmappedBytes\trssKiB\trootReadCalls\trootReadBytes\n");
        try (var recording = new Recording()) {
            // Select diagnostic events explicitly: profile.jfc also captures system process arguments.
            recording.enable(Phase.class);
            recording.enable("jdk.ObjectAllocationSample").with("throttle", "1000/s");
            recording.enable("jdk.ExecutionSample").withPeriod(Duration.ofMillis(10));
            recording.enable("jdk.NativeMethodSample").withPeriod(Duration.ofMillis(10));
            for (String event : List.of("jdk.GCHeapSummary", "jdk.GarbageCollection", "jdk.GCPhasePause",
                    "jdk.MetaspaceSummary", "jdk.DataLoss")) recording.enable(event);
            recording.start();
            snapshot("startup");
            var prepared = phase("prepare", () -> KernelResources.prepare(TestSources.androidBoot(counted(input))));
            if (!(prepared instanceof PreparationOutcome.Ready ready))
                throw new IllegalStateException("preparation did not return Ready");
            var owner = ready.resources();
            try {
                var resource = owner.resources().stream().filter(Arm64Image.class::isInstance)
                        .findFirst().orElseThrow();
                if (mode.equals("extract")) {
                    var outcome = phase("extract", () -> KernelExtractors.btf().extract(request, resource));
                    if (!(outcome instanceof ExtractionOutcome.Completed<ProviderFactReport> completed))
                        throw new IllegalStateException("extraction did not complete");
                    phase("output", () -> {
                        try (var writer = Files.newBufferedWriter(output.resolve("report.txt"))) {
                            var report = completed.report();
                            writer.write("producer=" + report.producer() + "\n");
                            writer.write("attempts=" + report.attempts() + "\n");
                            writer.write("sources=" + report.sources() + "\n");
                            for (var query : request.queries()) {
                                writer.write("query=" + query + "\n");
                                writer.write("result=" + report.result(query) + "\n");
                            }
                        }
                        return null;
                    });
                } else {
                    var counts = new TreeMap<String, Long>();
                    try (var writer = Files.newBufferedWriter(output.resolve("records.txt"))) {
                        var outcome = phase("scan-and-output", () -> KernelExtractors.btf().scan(request, resource, record -> {
                            counts.merge(record.getClass().getSimpleName(), 1L, Long::sum);
                            try { writer.write(record.toString()); writer.newLine(); }
                            catch (IOException failure) { throw new UncheckedIOException(failure); }
                        }));
                        if (!(outcome instanceof ExtractionOutcome.Completed<?>))
                            throw new IllegalStateException("scan did not complete");
                    }
                    Files.writeString(output.resolve("record-counts.txt"), counts.toString() + "\n");
                }
            } finally {
                phase("close", () -> { owner.close(); return null; });
            }
            recording.stop();
            recording.dump(output.resolve("profile.jfr"));
        }
        BtfProfileSummary.write(output.resolve("profile.jfr"), output.resolve("hotspots.tsv"));
        System.out.println("PROFILE_COMPLETE mode=" + mode + " rootReadCalls=" + rootCalls.get()
                + " rootReadBytes=" + rootBytes.get());
    }

    @FunctionalInterface private interface Action<T> { T run() throws Exception; }
    private <T> T phase(String name, Action<T> action) throws Exception {
        var event = new Phase();
        event.phase = name;
        long calls = rootCalls.get(), bytes = rootBytes.get();
        event.begin();
        try {
            T result = action.run();
            event.completed = true;
            return result;
        } finally {
            event.end();
            event.rootReadCalls = rootCalls.get() - calls;
            event.rootReadBytes = rootBytes.get() - bytes;
            event.commit();
            snapshot(name);
        }
    }

    private void snapshot(String phase) throws Exception {
        var memory = ManagementFactory.getMemoryMXBean();
        var heap = memory.getHeapMemoryUsage();
        long direct = 0, mapped = 0;
        for (var pool : ManagementFactory.getPlatformMXBeans(BufferPoolMXBean.class)) {
            if (pool.getName().equals("direct")) direct = pool.getMemoryUsed();
            if (pool.getName().equals("mapped")) mapped = pool.getMemoryUsed();
        }
        String line = phase + "\t" + heap.getUsed() + "\t" + heap.getCommitted() + "\t"
                + memory.getNonHeapMemoryUsage().getUsed() + "\t" + direct + "\t" + mapped + "\t"
                + rssKiB() + "\t" + rootCalls.get() + "\t" + rootBytes.get() + "\n";
        Files.writeString(output.resolve("phases.tsv"), line, StandardOpenOption.APPEND);
        var server = ManagementFactory.getPlatformMBeanServer();
        String nmt = (String) server.invoke(new ObjectName("com.sun.management:type=DiagnosticCommand"),
                "vmNativeMemory", new Object[] {new String[] {"summary", "scale=KB"}},
                new String[] {String[].class.getName()});
        if (nmt.contains("not enabled")) throw new IllegalStateException("launch with NativeMemoryTracking=summary");
        Files.writeString(output.resolve("nmt-" + phase + ".txt"), nmt);
        System.out.print(line);
    }

    /** RSS is an OS observation, distinct from heap-used and NMT committed; -1 means unavailable. */
    private static long rssKiB() throws Exception {
        if (!Files.isExecutable(Path.of("/bin/ps"))) return -1;
        Process ps = new ProcessBuilder("/bin/ps", "-o", "rss=", "-p",
                Long.toString(ProcessHandle.current().pid())).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        String value = new String(ps.getInputStream().readAllBytes()).trim();
        return ps.waitFor() == 0 && !value.isEmpty() ? Long.parseLong(value) : -1;
    }

    private ArtifactSource counted(Path input) {
        var source = JdkSources.from(input);
        return () -> {
            var delegate = source.openRead();
            return new ArtifactSource.ReadLease() {
                public long size() { return delegate.size(); }
                public ByteBuffer readFully(long offset, int length) throws IOException {
                    rootCalls.incrementAndGet();
                    ByteBuffer bytes = delegate.readFully(offset, length);
                    rootBytes.addAndGet(bytes.remaining());
                    return bytes;
                }
                public void readInto(long offset, ByteBuffer target) throws IOException {
                    rootCalls.incrementAndGet();
                    int start = target.position();
                    try { delegate.readInto(offset, target); }
                    finally { rootBytes.addAndGet(target.position() - start); }
                }
                public void close() throws IOException { delegate.close(); }
            };
        };
    }

    /** The same 17 requests as the existing Sony full-output performance caller. */
    static AnalysisRequest request() {
        var queries = new ArrayList<FactQuery<?>>();
        for (String field : List.of("prio", "pid", "tgid", "atomic_flags", "comm", "cred", "normal_prio",
                "pi_blocked_on", "pi_lock", "pi_top_task", "pi_waiters", "real_cred", "sched_task_group", "seccomp.mode", "tasks"))
            queries.add(new FactQuery.MemberOffset(FactScope.kernelImage(), "task_struct", List.of(field.split("\\.")),
                    new VerificationPolicy.RequireIndependentFamilies(1), ProviderSelection.of(ProviderKind.BTF)));
        for (String name : List.of("task_struct", "cred")) queries.add(FactQuery.structLayout(name, ProviderKind.BTF));
        return new AnalysisRequest(queries);
    }

    private static String sha(Path input) throws Exception {
        var digest = MessageDigest.getInstance("SHA-256");
        try (var stream = Files.newInputStream(input)) {
            byte[] buffer = new byte[65_536];
            for (int n; (n = stream.read(buffer)) != -1;) digest.update(buffer, 0, n);
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
