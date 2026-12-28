# Read your first symbol

**English** · [简体中文](first-symbol_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

## Run the bundled example

Use JDK 21 for the repository wrapper and run this command from the
repository root. The [Java project](../../samples/first-symbol/java)
resolves KSE 1.0.0 from Maven Central, loads the bundled file and prints `0x1020`.

```sh
./gradlew -q -p samples/first-symbol/java run
```

To use your own map, replace the file path and symbol name in this command.
Gradle runs the sample in `samples/first-symbol/java`. Absolute paths also work.

```sh
./gradlew -q -p samples/first-symbol/java run --args='map ../shared/System.map example_start'
```

## Add the lookup to your own project

This standalone version includes the adapter, lookup and `main` in one file.
It uses the default package. The repository examples put the same helper
in package `example` and keep the launcher separate. Choose one layout.

Start with a Java 17 project that has the [main dependency](../guides/installation.md).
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
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactResult;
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
            public long size() {
                return bytes.length;
            }

            public ByteChunk readFully(long offset, int length) throws IOException {
                if (offset < 0 || length < 1 || length > ByteChunk.MAX_BYTES
                        || offset > bytes.length - length) {
                    throw new IOException("Invalid read range");
                }
                var window = ByteBuffer.wrap(bytes, (int) offset, length);
                return ByteChunk.copyOf(window.asReadOnlyBuffer());
            }

            public void close() {
            }
        };
    }

    public static String lookup(ArtifactSource source, String name) {
        var query = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var report = KernelExtractors.extract(KernelSource.systemMap(source), query);
        var result = report.result(query);
        if (!result.usable()) {
            var message = new StringBuilder(explain(result));
            for (var candidate : result.candidates()) {
                long bits = candidate.value().value().toBits();
                message.append("\n  candidate = 0x").append(Long.toUnsignedString(bits, 16));
            }
            return message.toString();
        }
        var address = result.candidates().get(0).value();
        return "0x" + Long.toUnsignedString(address.value().toBits(), 16);
    }

    /** Explain an unusable result without guessing which candidate to trust. */
    public static String explain(FactResult<?> result) {
        var message = new StringBuilder()
                .append(result.state()).append(" (complete=").append(result.complete()).append(")");
        for (var attempt : result.attempts()) {
            message.append("\n  ").append(attempt.state());
            if (!"none".equals(attempt.reason().value())) {
                message.append(" ").append(attempt.reason());
            }
        }
        for (var diagnostic : result.diagnostics()) {
            message.append("\n  diagnostic = ").append(diagnostic);
        }
        if (!result.candidates().isEmpty() || !result.recoveredCandidates().isEmpty()) {
            message.append("\n  candidates = ").append(result.candidates().size())
                    .append(", recovered = ").append(result.recoveredCandidates().size());
        }
        return message.toString();
    }

    public static void main(String[] args) throws IOException {
        byte[] bytes = Files.readAllBytes(Path.of("System.map"));
        System.out.println(lookup(snapshot(bytes), "example_start"));
    }
}
```

For a standalone Gradle project, put `FirstSymbol.java` under `src/main/java/`
and `System.map` beside this `build.gradle.kts`.

```kotlin
plugins { application }
repositories { mavenCentral() }
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:1.0.0")
}
application { mainClass.set("FirstSymbol") }
```

Run `./gradlew -q run` using the application's wrapper, or run `FirstSymbol.main`
with the directory containing `System.map` as the working directory.
Expect `0x1020`, the static virtual address in the second row. The first
`value()` unwraps the candidate into a typed address. The second gives its
unsigned number. Change only the queried name to `example_missing` to see
the difference between an absent name and an unreadable file.

```text
NO_CANDIDATE (complete=true)
  MISS symbol.not_found
```

If the file cannot be read, `Files.readAllBytes` throws `IOException` before
KSE receives any input. The [file-backed adapter](#read-a-large-file-without-copying-it)
opens the file inside KSE and can instead produce `resource.open_failed`.

With the current source, keep the same input and query to [run in the background and read progress](../guides/async-extraction.md).

## Why the adapter?

KSE asks for byte ranges. Each call to `openRead()` must return a fresh lease
whose size and contents stay fixed. KSE closes the lease. This example keeps
a private copy in memory, so closing it needs no work.

For large files, use positional reads against a stable file snapshot instead
of copying the whole file. Read the full requested range or throw
`IOException`. Each lease should close its own handle. Keep the source itself
available for as long as your application needs it.

Next, [try a boot image or another input](extraction.md) or
[learn to handle partial results](../guides/reading-results.md).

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
