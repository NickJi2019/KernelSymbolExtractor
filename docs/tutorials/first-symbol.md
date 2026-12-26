# Read your first symbol

## Run the bundled example

After installing the main library in your local Maven repository as shown in
the [README](../../README.md#use-a-local-build), run
this command from the repository root. The [Java project](../../samples/first-symbol/java)
loads the bundled file and prints `0x1020`.

```sh
./gradlew -q -p samples/first-symbol/java run
```

## Add the lookup to your own project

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

For a standalone Gradle project, add `mavenLocal()` to the dependency
repositories in `settings.gradle.kts`, as shown in the
[README](../../README.md#use-a-local-build). Put the Java file under `src/main/java/` and
`System.map` beside this `build.gradle.kts`.

```kotlin
plugins { application }
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:0.1.0")
}
application { mainClass.set("FirstSymbol") }
```

Run `./gradlew -q run` with the application's wrapper, or run `FirstSymbol.main` with the directory containing `System.map` as the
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

## Read a large file without copying it

Add this method to `FirstSymbol`. Replace the two statements in `main` with
`System.out.println(lookup(file(Path.of("System.map")), "example_start"));`.
Use a private, immutable copy of the input on disk. Opening a channel fixes
neither the file contents nor the path across leases.

```java
static ArtifactSource file(Path path) {
    return () -> {
        var channel = java.nio.channels.FileChannel.open(path);
        final long size;
        try {
            size = channel.size();
        } catch (IOException failure) {
            try { channel.close(); } catch (IOException close) { failure.addSuppressed(close); }
            throw failure;
        }
        return new ArtifactSource.ReadLease() {
            public long size() { return size; }

            public ByteChunk readFully(long offset, int length) throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > size - length) {
                    throw new IOException("Invalid read range");
                }
                var buffer = ByteBuffer.allocate(length);
                while (buffer.hasRemaining()) {
                    if (channel.read(buffer, offset + buffer.position()) <= 0) {
                        throw new IOException("Incomplete file read");
                    }
                }
                return ByteChunk.copyOf(buffer.flip().asReadOnlyBuffer());
            }

            public void close() throws IOException { channel.close(); }
        };
    };
}
```

## See a conflict

Replace the body of `main` with the following. The second snapshot deliberately
disagrees with the first. Expect `CONFLICT` followed by two addresses in
unspecified order. Preserve both for diagnosis.

```java
var first = snapshot(Files.readAllBytes(Path.of("System.map")));
var second = snapshot("0000000000001030 T example_start\n"
        .getBytes(java.nio.charset.StandardCharsets.US_ASCII));
var query = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
var result = KernelExtractors.extract(java.util.List.of(
        KernelSource.systemMap(first), KernelSource.systemMap(second)), query).result(query);
System.out.println(result.state());
for (var candidate : result.candidates()) {
    System.out.println("0x" + Long.toUnsignedString(candidate.value().value().toBits(), 16));
}
```
