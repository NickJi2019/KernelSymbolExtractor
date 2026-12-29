/*
 * Demonstrates all six providers and streaming scans on small, synthetic inputs.
 */

package example;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeChild;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeRecord;
import io.github.nickji2019.kernelsymbolextractor.api.devicetree.DeviceTreeView;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.InitializedValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.MemberResult;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.provider.AnalysisSummary;
import io.github.nickji2019.kernelsymbolextractor.api.provider.KernelRecord;
import io.github.nickji2019.kernelsymbolextractor.api.provider.ProviderCall;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import java.nio.ByteBuffer;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTable;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.FdtBlob;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelInput;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SymbolText;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSelection;

import java.io.IOException;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/** Provides static examples for common Kernel Symbol Extractor operations. */
public final class Examples {
    /**
     * Prints the named symbol, its text-relative offset and the neighbor after the given address.
     */
    public static void symbols(ByteBuffer input, String name, UInt64 after) {
        var source = KernelSource.systemMap(input);
        var address = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var relative = FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE);
        var next =
                FactQuery.symbolNeighbor(
                        after, AddressSpace.STATIC_VIRTUAL, SymbolNeighborDirection.AFTER);
        var report = KernelExtractors.extract(source, address, relative, next);
        answer(name, report.result(address))
                .ifPresent(value -> System.out.println(name + " = " + hex(value.value())));
        answer("relative to _text", report.result(relative))
                .ifPresent(
                        value -> System.out.println("relative to _text = " + hex(value.value())));
        answer("neighbor", report.result(next))
                .ifPresent(
                        value -> {
                            for (var alias : value.aliases()) {
                                System.out.println("after " + hex(after) + " = " + alias.name());
                            }
                        });
    }

    /** Queries BTF type-member and enum facts for the requested names. */
    public static void types(
            ByteBuffer input,
            BtfTarget target,
            String type,
            String member,
            String enumType,
            String constant) {
        var source = KernelSource.rawBtf(input, target);
        var size = FactQuery.typeSize(type);
        var offset = FactQuery.memberOffset(type, member);
        var layout = FactQuery.structLayout(type);
        var enumValue = FactQuery.enumValue(enumType, constant);
        var report = KernelExtractors.extract(source, size, offset, layout, enumValue);
        answer("sizeof(" + type + ")", report.result(size))
                .ifPresent(
                        value ->
                                System.out.println(
                                        "sizeof("
                                                + type
                                                + ") = "
                                                + value.value().toUnsignedString()));
        answer(member + " offset", report.result(offset))
                .ifPresent(
                        value ->
                                System.out.println(
                                        member + " offset = " + value.value().toUnsignedString()));
        answer("layout", report.result(layout))
                .ifPresent(
                        value -> {
                            for (var field : value.layout().members()) {
                                System.out.println("member = " + field.name());
                            }
                        });
        answer(enumType + "." + constant, report.result(enumValue))
                .ifPresent(
                        value ->
                                System.out.println(
                                        enumType + "." + constant + " = " + value.value()));
    }

    /** Checks whether a synthetic function returns 42 on every normal return path. */
    public static void code() {
        // A synthetic ARM64 Image with one function at byte 256.
        var image = ByteBuffer.allocate(512).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, image.capacity());
        image.putInt(56, 0x644d5241); // ARM64 Image magic
        image.putInt(256, 0x52800540); // mov w0, #42
        image.putInt(260, 0xd65f03c0); // ret
        var symbols = "0000000000001000 T _text\n0000000000001100 T sample_answer\n";
        var sources =
                List.of(
                        KernelSource.arm64Image(FirstSymbol.snapshot(image.array())),
                        KernelSource.systemMap(
                                FirstSymbol.snapshot(symbols.getBytes(StandardCharsets.US_ASCII))));

        var query = FactQuery.codePredicate("sample_answer.returns_42");
        var rule =
                CodeRules.codePredicate(
                        query.key(),
                        CodePatterns.returnsAll(
                                CodePatterns.scope("sample_answer"),
                                CodePatterns.argument(0),
                                CodePatterns.u32(42)));
        var extractor = KernelExtractors.withCodeRules(new CodeRuleSet(List.of(rule)));
        var result = extractor.extract(sources, query).result(query);
        answer(query.key(), result)
                .ifPresent(flag -> System.out.println(query.key() + " = " + flag.value()));
    }

    /** Queries facts using a boot image and its kernel symbol information. */
    public static void boot(ByteBuffer input, String name, String type) {
        boot(KernelSource.androidBoot(input), name, type);
    }

    /** Uses a file or memory source directly, without an I/O callback wrapper. */
    public static void boot(KernelSource source, String name, String type) {
        var symbol = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var size = FactQuery.typeSize(type);
        var report = KernelExtractors.extract(source, symbol, size);
        var address = report.result(symbol);
        System.out.println(
                name
                        + " = "
                        + (address.usable()
                                ? hex(address.candidates().get(0).value().value())
                                : FirstSymbol.explain(address)));
        var bytes = report.result(size);
        System.out.println(
                "sizeof("
                        + type
                        + ") = "
                        + (bytes.usable()
                                ? bytes.candidates().get(0).value().value().toUnsignedString()
                                : FirstSymbol.explain(bytes)));
    }

    /** Combines boot and map inputs with a text-image offset to query initialized data. */
    public static void initialized(
            ByteBuffer boot,
            ByteBuffer map,
            String name,
            String type,
            UInt64 textImageOffset)
            throws IOException {
        try (var kernel = prepare(KernelSource.androidBoot(boot));
                var symbols = prepare(KernelSource.systemMap(map))) {
            var image = only(kernel, Arm64Image.class);
            var text = only(symbols, SymbolText.class);
            var layout = FactQuery.structLayout(type);
            var position = FactQuery.symbol(name, AddressSpace.TEXT_RELATIVE);
            var object = FactQuery.initializedObject(name, type);
            var request = AnalysisRequest.of(layout, position, object);
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    request,
                                    List.of(image, text),
                                    Map.of(image, textImageOffset),
                                    List.of());
            var report = completed(outcome);
            var decoded = answer(name, report.result(object));
            if (!decoded.isPresent()) {
                answer("layout", report.result(layout));
                answer("position", report.result(position));
                return;
            }
            for (var member : decoded.get().value().members()) {
                var field = name + "." + member.layout().name();
                if (member.read() instanceof MemberResult.Value read
                        && read.value() instanceof InitializedValue.IntegerValue integer) {
                    System.out.println(field + " = " + integer.bits().toUnsignedString());
                } else {
                    System.out.println(field + " = " + member.read());
                }
            }
        }
    }

    /** Reads the selected node, a root property, compatible strings and memory ranges. */
    public static void tree(ByteBuffer source, String path, String property)
            throws IOException {
        var selected = KernelSource.rawFdt(source);
        var child = DeviceTreeChild.index(KernelInput.rawFdt(selected), 0);
        var view = DeviceTreeView.base(child);
        try (var owner = prepare(selected)) {
            var blob = only(owner, FdtBlob.class);
            var node = FactQuery.deviceTreeNode(view, path);
            var rootProperty = FactQuery.deviceTreeProperty(view, "/", property);
            var compatible = FactQuery.deviceTreeCompatible(view, "/");
            var memory = FactQuery.deviceTreeMemory(view);
            var reserved = FactQuery.deviceTreeReservedMemory(view);
            var request = AnalysisRequest.of(node, rootProperty, compatible, memory, reserved);
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    request, List.of(), Map.of(), Map.of(child, blob), List.of());
            var report = completed(outcome);
            answer("node", report.result(node))
                    .ifPresent(value -> System.out.println("node = " + value.path()));
            answer(property, report.result(rootProperty))
                    .ifPresent(
                            value -> {
                                byte[] bytes = value.bytes();
                                if (property.equals("model")
                                        && bytes.length > 0
                                        && bytes[bytes.length - 1] == 0) {
                                    var model =
                                            new String(
                                                    bytes,
                                                    0,
                                                    bytes.length - 1,
                                                    StandardCharsets.UTF_8);
                                    System.out.println("model = " + model);
                                } else {
                                    System.out.println(property + " length = " + bytes.length);
                                }
                            });
            answer("compatible", report.result(compatible))
                    .ifPresent(value -> System.out.println("compatible = " + value.values()));
            answer("memory", report.result(memory))
                    .ifPresent(
                            value -> {
                                for (var range : value.ranges()) {
                                    System.out.println(
                                            "memory = "
                                                    + hex(range.base())
                                                    + " size "
                                                    + hex(range.size()));
                                }
                            });
            answer("reserved", report.result(reserved))
                    .ifPresent(
                            value -> {
                                for (var range : value.ranges()) {
                                    System.out.println(
                                            "reserved = "
                                                    + hex(range.base())
                                                    + " size "
                                                    + hex(range.size()));
                                }
                            });
        }
    }

    /** Streams symbol records whose names contain the requested fragment. */
    public static void scanSymbols(ByteBuffer input, String fragment) throws IOException {
        try (var owner = prepare(KernelSource.systemMap(input))) {
            var text = only(owner, SymbolText.class);
            var selection = new SymbolSelection.AllFragments(List.of(fragment), SymbolFilter.any());
            var count = new ScanCount();
            var outcome =
                    KernelExtractors.scanSymbols(
                            text,
                            selection,
                            record -> {
                                count.check(record);
                                if (record instanceof KernelRecord.SymbolMatch) count.observed++;
                            });
            count.print("matching symbol records", outcome);
        }
    }

    /** Streams matching type records from a BTF artifact. */
    public static void scanTypes(ByteBuffer input, BtfTarget target, String type)
            throws IOException {
        try (var owner = prepare(KernelSource.rawBtf(input, target))) {
            var table = only(owner, BtfTable.class);
            var request = AnalysisRequest.of(FactQuery.typeSize(type));
            var call = new ProviderCall<>(KernelExtractors.btf(), table);
            var count = new ScanCount();
            var outcome =
                    KernelExtractors.scan(
                            request,
                            call,
                            record -> {
                                count.check(record);
                                if (record instanceof KernelRecord.ScalarCandidate)
                                    count.observed++;
                            });
            count.print("BTF scalar observations", outcome);
        }
    }

    /** Streams device-tree records from an FDT input. */
    public static void scanTree(ByteBuffer input) throws IOException {
        try (var owner = prepare(KernelSource.rawFdt(input))) {
            var blob = only(owner, FdtBlob.class);
            var count = new ScanCount();
            var outcome =
                    KernelExtractors.scanDeviceTree(
                            blob,
                            record -> {
                                if (record instanceof DeviceTreeRecord.Node) count.observed++;
                            });
            count.print("nodes", outcome);
        }
    }

    /** Queries a physical-layout fact from the supplied artifact and labels the output. */
    public static void physical(ByteBuffer source, String label) throws IOException {
        var selected = KernelSource.rawFdt(source);
        var child = DeviceTreeChild.index(KernelInput.rawFdt(selected), 0);
        var view = DeviceTreeView.base(child);
        try (var owner = prepare(selected)) {
            var blob = only(owner, FdtBlob.class);
            var region = FactQuery.physicalRegion(view, label);
            var load = FactQuery.kernelPhysicalLoad(view);
            var offset = FactQuery.kernelPhysicalOffset(view);
            var request = AnalysisRequest.of(region, load, offset);
            var outcome =
                    KernelExtractors.analyzer()
                            .analyzePrepared(
                                    request, List.of(), Map.of(), Map.of(child, blob), List.of());
            var report = completed(outcome);
            answer(label, report.result(region))
                    .ifPresent(
                            value -> {
                                var range = value.range();
                                System.out.println(
                                        label
                                                + " = "
                                                + hex(range.base())
                                                + " size "
                                                + hex(range.size()));
                            });
            answer("kernel load", report.result(load))
                    .ifPresent(value -> System.out.println("kernel load = " + hex(value.value())));
            answer("physical offset", report.result(offset))
                    .ifPresent(
                            value -> System.out.println("physical offset = " + hex(value.value())));
        }
    }

    // The callbacks are synchronous. Keep only a counter and the first failure reason.
    /** Tracks the number of scanned records for an example. */
    static final class ScanCount {
        long observed;
        String problem;

        /** Counts one emitted kernel record. */
        void check(KernelRecord record) {
            if (problem != null) return;
            if (record instanceof KernelRecord.SourceEnd end && end.state() != SourceState.READY) {
                problem = end.state() + " " + end.reason();
            } else if (record instanceof KernelRecord.FactEnd.Partial partial) {
                problem = "PARTIAL " + partial.reason();
            }
        }

        /** Prints the summary or failure details of a scan outcome. */
        void print(String label, ExtractionOutcome<AnalysisSummary> outcome) {
            if (!(outcome instanceof ExtractionOutcome.Completed<AnalysisSummary> done)) {
                System.out.println(label + " unavailable: " + outcome);
                return;
            }
            var summary = done.report();
            var sources = summary.sourceCounts();
            boolean ready =
                    problem == null
                            && !summary.providers().isEmpty()
                            && sources.getOrDefault(SourceState.READY, 0L) > 0;
            for (var provider : summary.providers()) {
                if (provider.terminal() != ProviderTerminalState.COMPLETED) {
                    ready = false;
                    System.out.println(
                            provider.kind() + " " + provider.terminal() + " " + provider.reason());
                }
            }
            for (var entry : sources.entrySet()) {
                if (entry.getKey() != SourceState.READY && entry.getValue() > 0) ready = false;
            }
            if (ready) {
                System.out.println(label + " = " + observed);
            } else {
                if (problem != null) System.out.println(problem);
                System.out.println(
                        label + " incomplete, observed = " + observed + ", sources = " + sources);
            }
        }
    }

    /** Prints a fact result and returns its value when one is available. */
    static <T extends FactValue> Optional<T> answer(String label, FactResult<T> result) {
        if (!result.usable()) {
            System.out.println(label + " = " + FirstSymbol.explain(result));
            return Optional.empty();
        }
        return Optional.of(result.candidates().get(0).value());
    }

    /** Formats an unsigned 64-bit value as hexadecimal text. */
    static String hex(UInt64 value) {
        return "0x" + Long.toUnsignedString(value.toBits(), 16);
    }

    /**
     * Only the examples that bind a specific view or scan records need this deprecated method.
     * The caller closes the returned owner after the last read. For fact queries without an
     * explicit binding, see the direct call in FirstSymbol.lookup.
     */
    static PreparedResources prepare(KernelSource source) {
        var outcome = KernelResources.prepare(source);
        if (outcome instanceof PreparationOutcome.Ready ready) return ready.resources();
        throw new IllegalStateException(outcome.toString());
    }

    /** Selects the single prepared resource of the requested runtime type. */
    static <T> T only(PreparedResources owner, Class<T> type) {
        var matches =
                owner.resources().stream()
                        .filter(type::isInstance)
                        .collect(java.util.stream.Collectors.toList());
        if (matches.size() != 1) throw new IllegalStateException(owner.attempts().toString());
        return type.cast(matches.get(0));
    }

    /** Returns the completed combined report or fails with the outcome details. */
    static CombinedFactReport completed(ExtractionOutcome<CombinedFactReport> outcome) {
        if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
            return done.report();
        }
        throw new IllegalStateException(outcome.toString());
    }
}
