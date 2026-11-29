package io.github.nickji2019.kernelsymbolextractor.api;

/** The single built-in probe ownership and evidence-family table. */
public final class ProviderProbeCatalog {
    private ProviderProbeCatalog() {}

    public static boolean accepts(ProviderKind kind, ProbeSpec probe) {
        ModelSupport.require(kind, "kind");
        ModelSupport.require(probe, "probe");
        return switch (kind) {
            case BTF -> probe instanceof ProbeSpec.BtfMemberOffset
                    || probe instanceof ProbeSpec.MemberOffset
                    || probe instanceof ProbeSpec.BtfTypeSize
                    || probe instanceof ProbeSpec.BtfEnumValue
                    || probe instanceof ProbeSpec.BtfStructLayout;
            case SYMBOL -> probe instanceof ProbeSpec.SymbolAddress
                    || probe instanceof ProbeSpec.SymbolNeighbor;
            case ARM64_DISASSEMBLY -> false;
            case STATIC_DATA -> probe instanceof ProbeSpec.InitializedObject;
        };
    }

    public static boolean recognizerSupports(ProbeSpec probe) {
        return probe instanceof ProbeSpec.BtfMemberOffset
                || probe instanceof ProbeSpec.MemberOffset
                || probe instanceof ProbeSpec.BtfTypeSize
                || probe instanceof ProbeSpec.BtfEnumValue
                || probe instanceof ProbeSpec.SymbolAddress
                || probe instanceof ProbeSpec.SymbolNeighbor;
    }

    public static ProviderKind owner(ProbeSpec probe) {
        ModelSupport.require(probe, "probe");
        for (ProviderKind kind : ProviderKind.values()) if (accepts(kind, probe)) return kind;
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "probe");
    }

    public static EvidenceFamily family(ProviderKind kind) {
        return switch (ModelSupport.require(kind, "kind")) {
            case BTF -> EvidenceFamily.TYPE_INFO;
            case SYMBOL -> EvidenceFamily.SYMBOL_TABLE;
            case ARM64_DISASSEMBLY -> EvidenceFamily.CODE_ANALYSIS;
            case STATIC_DATA -> EvidenceFamily.IMAGE_DATA;
        };
    }
}
