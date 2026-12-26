/*
 * Maps provider kinds to supported probe specifications and evidence families.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** Built-in provider-to-probe capability relation and evidence-family metadata. */
public final class ProviderProbeCatalog {
    /** Prevents construction of the static probe-catalog utility. */
    private ProviderProbeCatalog() {}

    /**
     * Checks whether a provider kind can execute a given probe specification.
     *
     * @param kind provider kind
     * @param probe probe specification
     * @return whether the provider accepts the probe
     */
    public static boolean accepts(ProviderKind kind, ProbeSpec probe) {
        ModelSupport.require(kind, "kind");
        ModelSupport.require(probe, "probe");
        return switch (kind) {
            case BTF ->
                    probe instanceof ProbeSpec.BtfMemberOffset
                            || probe instanceof ProbeSpec.MemberOffset
                            || probe instanceof ProbeSpec.BtfTypeSize
                            || probe instanceof ProbeSpec.BtfEnumValue
                            || probe instanceof ProbeSpec.BtfStructLayout;
            case SYMBOL ->
                    probe instanceof ProbeSpec.SymbolAddress
                            || probe instanceof ProbeSpec.SymbolNeighbor;
            case STATIC_DATA -> probe instanceof ProbeSpec.InitializedObject;
            case DEVICE_TREE -> false;
            case PHYSICAL_LAYOUT -> false;
            case ARM64_DISASSEMBLY -> probe instanceof ProbeSpec.MemberOffset;
        };
    }

    /**
     * Returns the evidence family assigned to a provider kind.
     *
     * @param kind provider kind
     * @return evidence family associated with the provider
     */
    public static EvidenceFamily family(ProviderKind kind) {
        return switch (ModelSupport.require(kind, "kind")) {
            case BTF -> EvidenceFamily.TYPE_INFO;
            case SYMBOL -> EvidenceFamily.SYMBOL_TABLE;
            case STATIC_DATA -> EvidenceFamily.IMAGE_DATA;
            case DEVICE_TREE -> EvidenceFamily.IMAGE_METADATA;
            case PHYSICAL_LAYOUT -> EvidenceFamily.IMAGE_METADATA;
            case ARM64_DISASSEMBLY -> EvidenceFamily.CODE_ANALYSIS;
        };
    }
}
