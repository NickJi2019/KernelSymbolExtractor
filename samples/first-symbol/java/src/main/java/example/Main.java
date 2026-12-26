package example;

import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;

import java.io.IOException;
import java.nio.file.Path;

public class Main {
    public static void main(String[] args) throws IOException {
        try {
            if (args.length == 0) {
                System.out.println(FirstSymbol.lookup(bundled("System.map"), "example_start"));
            } else if (args.length == 1 && args[0].equals("all")) {
                runExamples();
            } else if (args.length == 3 && args[0].equals("map")) {
                var input = FileSource.file(Path.of(args[1]));
                System.out.println(FirstSymbol.lookup(input, args[2]));
            } else if (args.length == 4 && args[0].equals("boot")) {
                Examples.boot(FileSource.file(Path.of(args[1])), args[2], args[3]);
            } else {
                throw new IllegalArgumentException(
                        "Expected no arguments, all, map <file> <symbol>, or boot <file> <symbol> <type>");
            }
        } catch (KernelExtractionException error) {
            System.err.println(error.phase() + " " + error.detailCode());
            if ("resource.open_failed".equals(error.detailCode()) && args.length > 1) {
                System.err.println("Check file path and read access: " + Path.of(args[1]).toAbsolutePath());
            }
            System.exit(1);
        }
    }

    private static void runExamples() throws IOException {
        var map = bundled("System.map");
        var types = bundled("types.btf");
        var boot = bundled("boot.img");
        var board = bundled("board.dtb");
        Examples.symbols(map, "example_start", UInt64.fromBits(0x1010));
        Examples.types(types, BtfTarget.AARCH64_LE, "sample", "counter", "Mode", "ACTIVE");
        Examples.boot(boot, "sample_default", "sample");
        Examples.initialized(boot, bundled("objects.map"), "sample_default", "sample",
                UInt64.fromBits(0));
        Examples.tree(board, "/memory@1000", "model");
        Examples.physical(board, "DemoPool");
        Examples.scanSymbols(map, "example_");
        Examples.scanTypes(types, BtfTarget.AARCH64_LE, "sample");
        Examples.scanTree(board);
    }

    // Only the tiny example files are loaded in full.
    private static ArtifactSource bundled(String name) throws IOException {
        try (var input = Main.class.getResourceAsStream("/" + name)) {
            if (input == null) throw new IOException("Missing " + name);
            return FirstSymbol.snapshot(input.readAllBytes());
        }
    }
}
