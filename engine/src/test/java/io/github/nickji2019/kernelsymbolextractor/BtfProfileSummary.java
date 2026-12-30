package io.github.nickji2019.kernelsymbolextractor;

import jdk.jfr.consumer.*;
import java.io.*;
import java.nio.file.*;
import java.time.Instant;
import java.util.*;

/** Streaming JFR aggregation; allocation weights are estimates, never live-heap measurements. */
final class BtfProfileSummary {
    private record Window(String name, Instant start, Instant end) {}
    private record Hotspot(String phase, String kind, String site) {}

    static void write(Path recording, Path output) throws IOException {
        var windows = new ArrayList<Window>();
        try (var events = new RecordingFile(recording)) {
            while (events.hasMoreEvents()) {
                var event = events.readEvent();
                if (event.getEventType().getName().equals("kse.BtfPhase"))
                    windows.add(new Window(event.getString("phase"), event.getStartTime(), event.getEndTime()));
            }
        }
        var totals = new HashMap<Hotspot, Long>();
        var gc = new ArrayList<String>();
        try (var events = new RecordingFile(recording)) {
            while (events.hasMoreEvents()) {
                var event = events.readEvent();
                String phase = "outside-phases";
                for (var window : windows)
                    if (!event.getStartTime().isBefore(window.start()) && !event.getStartTime().isAfter(window.end())) {
                        phase = window.name(); break;
                    }
                String name = event.getEventType().getName();
                if (name.equals("jdk.ObjectAllocationSample")) {
                    long weight = event.getLong("weight");
                    String site = event.getClass("objectClass").getName() + " @ " + libraryFrame(event);
                    totals.merge(new Hotspot(phase, "allocation-sampled-bytes", site), weight, Long::sum);
                    totals.merge(new Hotspot(phase, "allocation-sampled-total", "all"), weight, Long::sum);
                } else if (name.equals("jdk.ExecutionSample")) {
                    totals.merge(new Hotspot(phase, "cpu-samples", topFrame(event) + " | " + libraryFrame(event)), 1L, Long::sum);
                } else if (name.equals("jdk.GCHeapSummary")) {
                    gc.add(phase + "\tgc-heap-used\t" + event.getLong("heapUsed") + "\t"
                            + event.getString("when") + " gcId=" + event.getInt("gcId"));
                } else if (name.equals("kse.BtfPhase")) {
                    totals.put(new Hotspot(event.getString("phase"), "phase-nanos", "elapsed"), event.getDuration().toNanos());
                    totals.put(new Hotspot(event.getString("phase"), "root-read-calls", "attempted"), event.getLong("rootReadCalls"));
                    totals.put(new Hotspot(event.getString("phase"), "root-read-bytes", "delivered"), event.getLong("rootReadBytes"));
                }
            }
        }
        var entries = new ArrayList<>(totals.entrySet());
        entries.sort(Comparator.comparing((Map.Entry<Hotspot, Long> e) -> e.getKey().phase())
                .thenComparing(e -> e.getKey().kind()).thenComparing(Map.Entry::getValue, Comparator.reverseOrder())
                .thenComparing(e -> e.getKey().site()));
        try (var writer = Files.newBufferedWriter(output)) {
            writer.write("phase\tkind\tvalue\tsite\n");
            for (var entry : entries) {
                var key = entry.getKey();
                writer.write(key.phase() + "\t" + key.kind() + "\t" + entry.getValue() + "\t" + key.site() + "\n");
            }
            for (String row : gc) writer.write(row + "\n");
        }
    }

    private static String frame(RecordedFrame frame) {
        var method = frame.getMethod();
        return method.getType().getName() + "." + method.getName() + ":" + frame.getLineNumber();
    }
    private static String topFrame(RecordedEvent event) {
        var stack = event.getStackTrace();
        return stack == null || stack.getFrames().isEmpty() ? "unsampled" : frame(stack.getFrames().get(0));
    }
    private static String libraryFrame(RecordedEvent event) {
        var stack = event.getStackTrace();
        if (stack != null) for (var frame : stack.getFrames()) {
            String name = frame.getMethod().getType().getName();
            if (name.startsWith("io.github.nickji2019.kernelsymbolextractor.") && !name.contains("BtfProfile"))
                return frame(frame);
        }
        return "no-library-frame";
    }
}
