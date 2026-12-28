package io.github.nickji2019.kernelsymbolextractor.cli;

import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

/** Measures the existing CLI input stages without changing the production heap or parser. */
public final class InputPreparationProfile {
    public static void main(String[] args) throws Exception {
        Path request = Path.of(args[0]);
        Path image = Path.of(args[1]);
        var bean = (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        RequestDocument document;
        try (var input = Files.newInputStream(request)) { document = RequestCodec.read(input); }
        Map<String, Path> binding = Map.of("kernel", image);
        for (int i = 0; i < 100; i++) document.bind(binding);
        long allocated = bean.getThreadAllocatedBytes(Thread.currentThread().getId());
        long start = System.nanoTime();
        long queries = 0;
        for (int i = 0; i < 1000; i++) queries += document.bind(binding).request().queries().size();
        System.out.println("bindIterations=1000 queries=" + queries + " nanos=" + (System.nanoTime() - start)
                + " allocated=" + (bean.getThreadAllocatedBytes(Thread.currentThread().getId()) - allocated));
        for (int i = 0; i < 3; i++) {
            start = System.nanoTime();
            Path snapshot;
            long size;
            try (var owner = SnapshotSources.capture(binding)) {
                snapshot = owner.sources().get("kernel");
                size = Files.size(snapshot);
                if (Files.mismatch(image, snapshot) != -1) throw new AssertionError("snapshot differs");
            }
            if (Files.exists(snapshot)) throw new AssertionError("snapshot remains after close");
            System.out.println("snapshotRound=" + i + " bytes=" + size + " copyCompareCloseNanos="
                    + (System.nanoTime() - start));
        }
    }
}
