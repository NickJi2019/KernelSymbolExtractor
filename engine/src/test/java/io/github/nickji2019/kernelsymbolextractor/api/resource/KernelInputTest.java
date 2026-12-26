/*
 * Tests kernel input factories' source identity, semantics, and validation rules.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/** Checks construction and validation behavior for kernel inputs. */
final class KernelInputTest {
    private final ArtifactSource source =
            () -> {
                throw new AssertionError("not opened");
            };

    /** Verifies factories retain the caller's source object and declared input semantics. */
    @Test
    void factoriesRetainCallerSourceIdentityAndDeclaredSemantics() {
        var target = BtfTarget.AARCH64_LE;
        var offset = UInt64.fromBits(0x1234);
        assertSame(source, KernelInput.androidBoot(source, target, offset).source());
        assertEquals(
                target,
                ((KernelInput.AndroidBoot) KernelInput.androidBoot(source, target, offset))
                        .target());
        assertEquals(
                offset,
                ((KernelInput.AndroidBoot) KernelInput.androidBoot(source, target, offset))
                        .textImageOffset());
        assertSame(source, KernelInput.arm64Image(source, target).source());
        assertSame(source, KernelInput.vmlinux(source, target).source());
        assertSame(source, KernelInput.rawBtf(source, target).source());
        assertSame(source, KernelInput.sysfsBtf(source, target).source());
        assertSame(source, KernelInput.systemMap(source).source());
        assertSame(source, KernelInput.kallsymsText(source, AddressSpace.STATIC_VIRTUAL).source());
        assertSame(source, KernelInput.procKallsyms(source).source());
    }

    /** Verifies required factory arguments and kallsyms address-space constraints are enforced. */
    @Test
    void requiredArgumentsAndKallsymsSpaceAreValidated() {
        assertThrows(ModelConstructionException.class, () -> KernelInput.systemMap(null));
        assertThrows(
                ModelConstructionException.class,
                () -> KernelInput.androidBoot(source, BtfTarget.AARCH64_LE, null));
        assertThrows(
                ModelConstructionException.class,
                () -> KernelInput.kallsymsText(source, AddressSpace.TEXT_RELATIVE));
    }
}
