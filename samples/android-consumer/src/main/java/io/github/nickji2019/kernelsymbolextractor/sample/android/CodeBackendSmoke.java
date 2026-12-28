/*
 * Provides Android sample code for invoking the library's code backend.
 */

package io.github.nickji2019.kernelsymbolextractor.sample.android;

import example.TaskRules;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.KernelExtractionCancelledException;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.List;
import io.github.nickji2019.kernelsymbolextractor.api.execution.*;

/** Public API smoke entry retained in the shrunk application, not a library implementation copy. */
public final class CodeBackendSmoke {
    /** Prevents instantiation of the code-backend smoke utility. */
    private CodeBackendSmoke() {}

    /** Creates an in-memory byte-array source for the smoke check. */
    private static ByteBuffer bytes(byte[] data) { return ByteBuffer.wrap(data); }

    /** Checks the sample code backend using a small in-memory artifact. */
    public static void verify() {
        var image = ByteBuffer.allocate(768).order(ByteOrder.LITTLE_ENDIAN);
        image.putLong(16, 768).putInt(56, 0x644d5241);
        int[] prio = {0xb9408400, 0x51019000, 0xd65f03c0};
        int[] ids = {
            0xd5384108,
            0xb40000a8,
            0xb9461d09,
            0xb9861908,
            0xaa098100,
            0xd65f03c0,
            0x928002a0,
            0xd65f03c0
        };
        for (int i = 0; i < prio.length; i++) image.putInt(256 + i * 4, prio[i]);
        for (int i = 0; i < ids.length; i++) image.putInt(384 + i * 4, ids[i]);
        var symbols =
                ("ffff000000000000 T _text\nffff000000000100 T task_prio\n"
                                + "ffff000000000180 T bpf_get_current_pid_tgid\nffff000000000180 T remove_waiter\n")
                        .getBytes(StandardCharsets.US_ASCII);
        var queries =
                new FactQuery.MemberOffset[] {
                    FactQuery.memberOffset("task_struct", "prio", ProviderKind.ARM64_DISASSEMBLY),
                    FactQuery.memberOffset("task_struct", "pid", ProviderKind.ARM64_DISASSEMBLY),
                    FactQuery.memberOffset("task_struct", "tgid", ProviderKind.ARM64_DISASSEMBLY)
                };
        var read = FactQuery.codePredicate("remove_waiter.reads_sp_el0");
        var absent = FactQuery.codePredicate("task_prio.reads_sp_el0");
        var report =
                KernelExtractors.withCodeRules(
                                TaskRules.create(),
                                CodeRules.codePredicate(
                                        read.key(),
                                        exists(
                                                scope("remove_waiter"),
                                                systemRegisterRead(
                                                        CodeRoot.SystemRegister.SP_EL0))),
                                CodeRules.codePredicate(
                                        absent.key(),
                                        exists(
                                                scope("task_prio"),
                                                systemRegisterRead(
                                                        CodeRoot.SystemRegister.SP_EL0))))
                        .extract(
                                List.of(
                                        KernelSource.arm64Image(bytes(image.array())),
                                        KernelSource.systemMap(bytes(symbols))),
                                queries[0],
                                queries[1],
                                queries[2],
                                read,
                                absent);
        if (!report.result(read).usable()
                || !report.result(read).candidates().get(0).value().value()
                || !report.result(absent).usable()
                || report.result(absent).candidates().get(0).value().value())
            throw new AssertionError("Packaged predicate true/false mismatch");
        long[] expected = {132, 0x618, 0x61c};
        for (int i = 0; i < queries.length; i++) {
            var result = report.result(queries[i]);
            var ordinary = report.output(queries[i]);
            var selected = report.output(queries[i], true);
            if (!ordinary.outputUsable()
                    || !selected.outputUsable()
                    || ordinary.rawResult() != result
                    || selected.rawResult() != result
                    || selected.state() != FactOutputState.VALUE)
                throw new AssertionError("Packaged output overload mismatch");
            if (!result.complete()
                    || !result.usable()
                    || result.candidates().size() != 1
                    || result.candidates().get(0).value().value().toBits() != expected[i])
                throw new AssertionError("Packaged Code result mismatch: " + result);
        }
    }
    /** Exercises async calls through the shrunk application graph. */
    public static void verifyAsync() throws Exception {
        byte[] data = "ffffff8008001000 T sample\n".getBytes(StandardCharsets.US_ASCII);
        var query = FactQuery.symbol("sample", AddressSpace.STATIC_VIRTUAL);
        var input = ByteBuffer.allocateDirect(data.length + 4);
        input.position(2);
        input.put(data);
        input.limit(data.length + 2).position(2).mark();
        var roots = List.of(KernelSource.systemMap(input), KernelSource.systemMap(ByteBuffer.wrap(data)));
        try (ExtractionTask task = KernelExtractors.extractAsync(roots, new ExtractionOptions(2), query)) {
            var result = task.await();
            asyncCheck(result.result(query).usable());
            asyncEqual(0xffffff8008001000L, result.result(query).candidates().get(0).value().value().toBits());
            asyncEqual(KernelExtractors.extract(roots, new ExtractionOptions(1), query).result(query), result.result(query));
            asyncEqual(ExtractionState.SUCCEEDED, task.progress().state());
            asyncEqual(task.progress().totalUnits().getAsLong(), task.progress().completedUnits());
            asyncEqual(2, input.position());
            asyncEqual(data.length + 2, input.limit());
            asyncEqual(2, input.reset().position());
            input.put(2, (byte) 'x');
            asyncEqual(0xffffff8008001000L, result.result(query).candidates().get(0).value().value().toBits());
        }
        try (ExtractionTask task = KernelExtractors.extractAsync(roots.get(1), query)) {
            if (task.cancel()) {
                try { task.await(); throw new AssertionError("expected cancellation"); }
                catch (KernelExtractionCancelledException expected) { }
                asyncEqual(ExtractionState.CANCELLED, task.progress().state());
            } else {
                asyncCheck(task.await().result(query).usable());
                asyncEqual(ExtractionState.SUCCEEDED, task.progress().state());
            }
        }
    }

    private static void asyncCheck(boolean condition) {
        if (!condition) throw new AssertionError("async consumer condition failed");
    }

    private static void asyncEqual(Object expected, Object actual) {
        if (!java.util.Objects.equals(expected, actual))
            throw new AssertionError("async consumer mismatch: " + expected + " != " + actual);
    }
}
