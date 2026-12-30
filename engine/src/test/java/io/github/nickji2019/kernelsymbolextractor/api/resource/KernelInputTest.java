/*
 * Tests kernel input factories' source identity, semantics, and validation rules.
 */

package io.github.nickji2019.kernelsymbolextractor.api.resource;

import io.github.nickji2019.kernelsymbolextractor.internal.input.ArtifactSource;
import io.github.nickji2019.kernelsymbolextractor.TestSources;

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
        var boot = KernelSource.androidBoot(java.nio.ByteBuffer.allocate(1));
        var bootInput = (KernelInput.AndroidBoot) KernelInput.androidBoot(boot, target, offset);
        assertSame(boot, bootInput.source());
        assertEquals(target, bootInput.target());
        assertEquals(offset, bootInput.textImageOffset());
        var image = KernelSource.arm64Image(java.nio.ByteBuffer.allocate(1));
        assertSame(image, KernelInput.arm64Image(image, target).source());
        var elf = KernelSource.elfVmlinux(java.nio.ByteBuffer.allocate(1));
        assertSame(elf, KernelInput.vmlinux(elf, target).source());
        var raw = KernelSource.rawBtf(java.nio.ByteBuffer.allocate(1), target);
        assertSame(raw, KernelInput.rawBtf(raw, target).source());
        var sysfs = KernelSource.sysfsBtf(java.nio.ByteBuffer.allocate(1), target);
        assertSame(sysfs, KernelInput.sysfsBtf(sysfs, target).source());
        var map = KernelSource.systemMap(java.nio.ByteBuffer.allocate(1));
        assertSame(map, KernelInput.systemMap(map).source());
        var saved = KernelSource.kallsymsText(java.nio.ByteBuffer.allocate(1), AddressSpace.STATIC_VIRTUAL);
        assertSame(saved, KernelInput.kallsymsText(saved, AddressSpace.STATIC_VIRTUAL).source());
        var proc = KernelSource.procKallsyms(java.nio.ByteBuffer.allocate(1));
        assertSame(proc, KernelInput.procKallsyms(proc).source());
        assertThrows(ModelConstructionException.class, () -> KernelInput.rawBtf(raw, BtfTarget.AARCH64_BE));
        assertThrows(ModelConstructionException.class, () -> KernelInput.sysfsBtf(sysfs, BtfTarget.AARCH64_BE));
        assertThrows(ModelConstructionException.class, () -> KernelInput.kallsymsText(saved, AddressSpace.RUNTIME_VIRTUAL));
    }

    /** Verifies required factory arguments and kallsyms address-space constraints are enforced. */
    @Test
    void requiredArgumentsAndKallsymsSpaceAreValidated() {
        assertThrows(ModelConstructionException.class, () -> TestSources.inputSystemMap((ArtifactSource) null));
        assertThrows(
                ModelConstructionException.class,
                () -> TestSources.inputAndroidBoot(source, BtfTarget.AARCH64_LE, null));
        assertThrows(
                ModelConstructionException.class,
                () -> TestSources.inputKallsymsText(source, AddressSpace.TEXT_RELATIVE));
    }
}
