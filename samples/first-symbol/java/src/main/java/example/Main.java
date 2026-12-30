/*
 * Provides the Java command-line entry point for the first-symbol sample.
 */

package example;

import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import java.nio.ByteBuffer;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;

import java.io.IOException;
import java.nio.file.Path;

/** Runs the first-symbol examples from the Java sample application. */
public class Main {
    /** Starts the command-line sample and reports I/O failures to the caller. */
    public static void main(String[] args) throws IOException {
        try {
            if (args.length == 0) {
                System.out.println(FirstSymbol.lookup(bundled("System.map"), "example_start"));
            } else if (args.length == 1 && args[0].equals("all")) {
                runExamples();
            } else if (args.length == 3 && args[0].equals("map")) {
                var source = KernelSource.systemMap(Path.of(args[1]));
                System.out.println(FirstSymbol.lookup(source, args[2]));
            } else if (args.length == 4 && args[0].equals("boot")) {
                Examples.boot(KernelSource.androidBoot(Path.of(args[1])), args[2], args[3]);
            } else {
                throw new IllegalArgumentException(
                        "Expected no arguments, all, map <file> <symbol>, or boot <file> <symbol> <type>");
            }
        } catch (KernelExtractionException error) {
            System.err.println(error.phase() + " " + error.detailCode());
            if ("resource.open_failed".equals(error.detailCode()) && args.length > 1) {
                System.err.println(
                        "Check file path and read access: " + Path.of(args[1]).toAbsolutePath());
            }
            System.exit(1);
        }
    }

    /** Runs all six provider examples and the streaming scans. */
    private static void runExamples() throws IOException {
        var map = bundled("System.map");
        var types = bundled("types.btf");
        var boot = bundled("boot.img");
        var board = bundled("board.dtb");
        Examples.symbols(map, "example_start", UInt64.fromBits(0x1010));
        Examples.types(types, BtfTarget.AARCH64_LE, "sample", "counter", "Mode", "ACTIVE");
        Examples.code();
        Examples.boot(boot, "sample_default", "sample");
        Examples.initialized(
                boot, bundled("objects.map"), "sample_default", "sample", UInt64.fromBits(0));
        Examples.tree(board, "/memory@1000", "model");
        Examples.physical(board, "DemoPool");
        Examples.scanSymbols(map, "example_");
        Examples.scanTypes(types, BtfTarget.AARCH64_LE, "sample");
        Examples.scanTree(board);
    }

    // Only the tiny example files are loaded in full.
    /** Opens a named artifact bundled with the sample resources. */
    private static ByteBuffer bundled(String name) throws IOException {
        try (var input = Main.class.getResourceAsStream("/" + name)) {
            if (input == null) throw new IOException("Missing " + name);
            return FirstSymbol.snapshot(input.readAllBytes());
        }
    }
}
