/*
 * Checks that public enum vocabularies remain closed and stable.
 */

package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.resource.*;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;

/** Tests the names of current object vocabulary enums. */
final class EnumVocabularyTest {
    /** Asserts that enum names exactly match the expected sequence. */
    private static void assertNames(Enum<?>[] values, String... expected) {
        assertArrayEquals(
                expected, java.util.Arrays.stream(values).map(Enum::name).toArray(String[]::new));
    }

    /** Checks the currently supported object vocabulary names. */
    @Test
    void currentObjectVocabulariesRemainClosed() {
        assertNames(
                AddressSpace.values(),
                "RUNTIME_VIRTUAL",
                "STATIC_VIRTUAL",
                "IMAGE_RELATIVE",
                "TEXT_RELATIVE",
                "PHYSICAL",
                "SECTION_RELATIVE");
        assertNames(
                OffsetBase.values(), "STRUCT_MEMBER", "TYPE_SIZE", "INSTRUCTION_PC", "IMAGE_BASE");
        assertNames(DistributionKind.values(), "RELEASE", "LOCAL");
        assertNames(SourceTreeState.values(), "CLEAN", "DIRTY", "UNKNOWN");
        assertNames(Endianness.values(), "LITTLE", "BIG");
        assertNames(
                SourceKind.values(),
                "RAW_BTF",
                "SYSFS_BTF_VMLINUX",
                "ANDROID_BOOT",
                "ARM64_IMAGE",
                "ELF_VMLINUX",
                "SYSTEM_MAP",
                "KALLSYMS_TEXT",
                "PROC_KALLSYMS",
                "RAW_FDT",
                "VENDOR_BOOT",
                "DTBO",
                "ELF_DEVICE_TREES",
                "IOMEM");
        assertNames(BtfTarget.values(), "AARCH64_LE", "AARCH64_BE");
        assertNames(
                SourceState.values(),
                "READY",
                "BTF_ABSENT",
                "FORMAT_UNSUPPORTED",
                "SOURCE_CORRUPT",
                "BTF_CORRUPT",
                "BTF_AMBIGUOUS",
                "TARGET_MISMATCH",
                "EMPTY",
                "READ_FAILED",
                "LIMIT_EXCEEDED",
                "SYMBOL_ABSENT",
                "SYMBOL_AMBIGUOUS",
                "REDACTED",
                "DENIED",
                "NOT_OPENED",
                "PARTIAL");
        assertNames(
                ArtifactConversionOperation.values(),
                "BOOT_KERNEL_SLICE",
                "IMAGE_BTF_SLICE",
                "ELF_BTF_SECTION",
                "GZIP_DECOMPRESS",
                "LZ4_LEGACY_DECOMPRESS",
                "VENDOR_BOOT_DTB_SLICE",
                "DTBO_ENTRY_SLICE",
                "ELF_PT_LOAD_FDT_SLICE",
                "ELF_SECTION_SLICE");
        assertNames(
                DetectedFormat.values(),
                "UNKNOWN",
                "ANDROID_BOOT",
                "ARM64_IMAGE",
                "RAW_BTF",
                "ELF",
                "GZIP",
                "LZ4_LEGACY",
                "SYMBOL_TEXT",
                "FDT",
                "VENDOR_BOOT",
                "DTBO",
                "ELF_SYMBOL_TABLE",
                "ELF_DATA_REGION",
                "IOMEM_TEXT");
        assertNames(
                EvidenceFamily.values(),
                "TYPE_INFO",
                "SYMBOL_TABLE",
                "RUNTIME_OBSERVATION",
                "IMAGE_METADATA",
                "IMAGE_DATA",
                "DERIVED",
                "CODE_ANALYSIS");
        assertNames(ProviderTerminalState.values(), "NOT_APPLICABLE", "COMPLETED", "FAILED");
        assertNames(VerificationLevel.values(), "SINGLE_SOURCE", "SAME_METHOD", "CROSS_METHOD");
        assertNames(DiagnosticSeverity.values(), "INFO", "WARNING", "ERROR");
        assertNames(RejectionStage.values(), "REQUEST_VALIDATION", "INPUT_ACQUISITION");
        assertNames(
                FailureStage.values(),
                "NATIVE_INTEGRITY",
                "NATIVE_INITIALIZATION",
                "COORDINATION",
                "RECONCILIATION",
                "CLEANUP",
                "RESOURCE",
                "INTERNAL_INVARIANT");
        assertNames(CancellationReason.values(), "CALLER_REQUEST");
        assertNames(
                ProviderKind.values(),
                "BTF",
                "SYMBOL",
                "STATIC_DATA",
                "DEVICE_TREE",
                "PHYSICAL_LAYOUT",
                "ARM64_DISASSEMBLY");
        assertNames(
                ModelConstructionException.Reason.values(),
                "NULL_FIELD",
                "NULL_ELEMENT",
                "COLLECTION_HARD_LIMIT",
                "INVALID_VALUE",
                "DUPLICATE_KEY");
    }
}
