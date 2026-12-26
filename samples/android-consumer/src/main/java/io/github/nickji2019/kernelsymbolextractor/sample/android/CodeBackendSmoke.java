/*
 * Provides Android sample code for invoking the library's code backend.
 */

package io.github.nickji2019.kernelsymbolextractor.sample.android;

import example.TaskRules;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.api.code.*;
import static io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns.*;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import java.nio.*;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Public API smoke entry retained in the shrunk application, not a library implementation copy. */
public final class CodeBackendSmoke {
    /** Prevents instantiation of the code-backend smoke utility. */
    private CodeBackendSmoke() {}

    /** Creates an in-memory byte-array source for the smoke check. */
    private static ArtifactSource bytes(byte[] data) {
        return () ->
                new ArtifactSource.ReadLease() {
                    /** Returns the byte-array length. */
                    public long size() {
                        return data.length;
                    }

                    /** Returns the requested byte-array range as a chunk. */
                    public ByteChunk readFully(long at, int count) {
                        return ByteChunk.copyOf(
                                ByteBuffer.wrap(data, Math.toIntExact(at), count)
                                        .slice()
                                        .asReadOnlyBuffer());
                    }

                    /** Implements the close contract without releasing any resources. */
                    public void close() {}
                };
    }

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
}
