# Read your first symbol

Start with a Java 17 project that has the [main dependency](../../README.md#consumer-requirements).
This example uses invented symbols and a small, local text file.

Create `System.map` in your working directory with these two lines.

```text
0000000000001000 T _text
0000000000001020 T example_start
```

Save the following as `FirstSymbol.java` in your Java source directory.

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ByteChunk;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;

public class FirstSymbol {
    public static ArtifactSource snapshot(byte[] input) {
        byte[] bytes = input.clone();
        return () -> new ArtifactSource.ReadLease() {
            public long size() { return bytes.length; }

            public ByteChunk readFully(long offset, int length) throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > bytes.length - length) {
                    throw new IOException("Invalid read range");
                }
                var window = ByteBuffer.wrap(bytes, (int) offset, length);
                return ByteChunk.copyOf(window.asReadOnlyBuffer());
            }

            public void close() { }
        };
    }

    public static String lookup(ArtifactSource source, String name) {
        var query = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var report = KernelExtractors.extract(KernelSource.systemMap(source), query);
        var result = report.result(query);
        if (!result.usable()) {
            return result.state() + " (complete=" + result.complete() + ")";
        }
        var address = result.candidates().get(0).value();
        return "0x" + Long.toUnsignedString(address.value().toBits(), 16);
    }

    public static void main(String[] args) throws IOException {
        byte[] bytes = Files.readAllBytes(Path.of("System.map"));
        System.out.println(lookup(snapshot(bytes), "example_start"));
    }
}
```

Run `FirstSymbol.main` with the directory containing `System.map` as the
working directory. Expect `0x1020`, the static virtual address in the second
row. The first `value()` unwraps the candidate into a typed address.
The second gives its unsigned number. Change the name to `example_missing`
to see `NO_CANDIDATE (complete=true)`.

## Why the adapter?

KSE asks for byte ranges. Each call to `openRead()` must return a fresh lease
whose size and contents stay fixed. KSE closes the lease. This example keeps
a private copy in memory, so closing it needs no work.

For large files, use positional reads against a stable file snapshot instead
of copying the whole file. Read the full requested range or throw
`IOException`. Each lease should close its own handle. Keep the source itself
available for as long as your application needs it.

Next, [query several facts and inspect conflicts](../guides/reading-results.md).
