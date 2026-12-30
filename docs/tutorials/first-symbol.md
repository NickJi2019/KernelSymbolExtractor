# Read your first symbol

**English** · [简体中文](first-symbol_ZH.md)

[Documentation home](../README.md) · [API entry points](../reference/api.md)

## Run the bundled example

Use JDK 21 for the repository wrapper and run this command from the
repository root. The [Java project](../../samples/first-symbol/java)
resolves KSE 1.1.0 from Maven Central, loads the bundled file and prints `0x1020`.

```sh
./gradlew -q -p samples/first-symbol/java run
```

To use your own map, replace the file path and symbol name in this command.
Gradle runs the sample in `samples/first-symbol/java`. Absolute paths also work.

```sh
./gradlew -q -p samples/first-symbol/java run --args='map ../shared/System.map example_start'
```

## Add the lookup to your own project

Add the [engine dependency](../guides/installation.md#jvm) and use Java 17 or later.
This program passes a file path directly, without a source adapter or loading the whole file first.

Create `System.map` in your working directory with two invented symbols:

```text
0000000000001000 T _text
0000000000001020 T example_start
```

Save this as `src/main/java/FirstSymbol.java`:

```java
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import java.nio.file.Path;

public class FirstSymbol {
    public static void main(String[] args) {
        var source = KernelSource.systemMap(Path.of("System.map"));
        var name = args.length == 0 ? "example_start" : args[0];
        var query = FactQuery.symbol(name, AddressSpace.STATIC_VIRTUAL);
        var report = KernelExtractors.extract(source, query);
        var result = report.result(query);
        if (result.usable()) {
            var address = result.candidates().get(0).value().value();
            System.out.println("0x" + Long.toUnsignedString(address.toBits(), 16));
        } else {
            System.out.println(result.state() + " complete=" + result.complete());
            result.attempts().forEach(attempt ->
                    System.out.println(attempt.state() + " " + attempt.reason().value()));
        }
    }
}
```

Place `System.map` beside the application's `build.gradle.kts`:

```kotlin
plugins { application }
repositories { mavenCentral() }
dependencies {
    implementation("io.github.nickji2019:kernel-symbol-extractor:1.1.0")
}
application { mainClass.set("FirstSymbol") }
```

Run `./gradlew -q run` with the application's wrapper, or run `FirstSymbol.main` with the directory
containing `System.map` as its working directory. Expect `0x1020`. KSE reads on demand and closes
its read channel before the synchronous call ends.

## Check the result

Read a candidate only when `usable()` is true. Returning a report does not mean every query has a usable value.
Pass `example_missing` as the program argument (`./gradlew -q run --args=example_missing`) and expect:

```text
NO_CANDIDATE complete=true
MISS symbol.not_found
```

If the file cannot be opened, the call can throw `KernelExtractionException` with `resource.open_failed`;
handle cancellation separately from extraction failure. See [call outcomes](../guides/reading-results.md#did-the-call-return-a-report).
`complete()` describes coverage and does not replace `usable()`; see the [result decision table](../guides/reading-results.md#when-can-i-take-the-value).

## Input ownership

This synchronous example requires the file to remain valid and unchanged until `extract` returns or throws.
For [async extraction](../guides/async-extraction.md), wait until cleanup finishes and the task becomes terminal;
requesting cancellation does not mean it has ended. See [input release timing](../reference/inputs.md#when-can-i-change-or-release-inputs)
for all three calling styles.

## Read a large file without copying it

The same `Path` entry works for large files without calling `Files.readAllBytes` first.
Opening a file does not freeze its contents; keep them stable during use. Preparing a compressed
image can create a decompressed temporary file.

For an existing array, use `KernelSource.systemMap(java.nio.ByteBuffer.wrap(bytes))` directly.
Make an independent copy only when you need to reuse or modify the original array early;
see [when a snapshot is needed](../reference/inputs.md#when-do-i-need-an-independent-snapshot).

## See a conflict

Replace the body of `main` with the following. The second source deliberately provides a different address.
Expect `CONFLICT` and two candidates in unspecified order. Listing them is for diagnosis, not selecting a usable value.

```java
var first = KernelSource.systemMap(Path.of("System.map"));
var bytes = "0000000000001030 T example_start\n"
        .getBytes(java.nio.charset.StandardCharsets.US_ASCII);
var second = KernelSource.systemMap(java.nio.ByteBuffer.wrap(bytes));
var query = FactQuery.symbol("example_start", AddressSpace.STATIC_VIRTUAL);
var result = KernelExtractors.extract(java.util.List.of(first, second), query).result(query);
System.out.println(result.state());
for (var candidate : result.candidates()) {
    System.out.println("0x" + Long.toUnsignedString(candidate.value().value().toBits(), 16));
}
```
