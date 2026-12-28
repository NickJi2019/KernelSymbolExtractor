package example;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.BtfTarget;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Queries two small fixtures from the first-symbol sample's shared directory. */
public final class AsyncLookup {
    private AsyncLookup() {}

    /** Optionally pass a symbol name and a type name to try missing answers. */
    public static void main(String[] args) throws IOException, InterruptedException {
        var map = FirstSymbol.snapshot(Files.readAllBytes(Path.of("System.map")));
        var btf = FirstSymbol.snapshot(Files.readAllBytes(Path.of("types.btf")));
        var sources = List.of(
                KernelSource.systemMap(map),
                KernelSource.sysfsBtf(btf, BtfTarget.AARCH64_LE));
        String name = args.length > 0 ? args[0] : "example_start";
        var symbol = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var size = FactQuery.typeSize(args.length > 1 ? args[1] : "sample");

        var task = KernelExtractors.extractAsync(sources, symbol, size);
        var report = task.await();

        var address = report.result(symbol);
        if (address.usable()) {
            long bits = address.candidates().get(0).value().value().toBits();
            System.out.println("0x" + Long.toUnsignedString(bits, 16));
        } else {
            System.out.println("Symbol: " + FirstSymbol.explain(address));
        }

        var bytes = report.result(size);
        if (bytes.usable()) {
            System.out.println(bytes.candidates().get(0).value().value().toUnsignedString());
        } else {
            System.out.println("Type: " + FirstSymbol.explain(bytes));
        }
    }
}
