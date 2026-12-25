package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;

/** Immutable provenance for one symbol coordinate used by a code relation. */
public record CodeRelationSymbolEvidence(Role role, String symbolName, UInt64 textRelativePc,
        UInt64 imageOffset, SymbolSource source,
        java.util.Optional<SupportingFact<FactValue.AddressValue>> backing) {
    public CodeRelationSymbolEvidence(Role role, String symbolName, UInt64 textRelativePc,
            UInt64 imageOffset, SymbolSource source) {
        this(role, symbolName, textRelativePc, imageOffset, source, java.util.Optional.empty());
    }
    public enum Role { CALLER, TARGET, TEXT_ANCHOR }

    public CodeRelationSymbolEvidence {
        ModelSupport.require(role, "role");
        ModelSupport.requireSymbolText(symbolName, "symbolName");
        ModelSupport.require(textRelativePc, "textRelativePc");
        ModelSupport.require(imageOffset, "imageOffset");
        ModelSupport.require(source, "source"); ModelSupport.require(backing, "backing");
        if (source == SymbolSource.PROVIDER_EVIDENCE) {
            if (backing.isEmpty()) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "providerSymbolEvidence");
            CodeSymbolEvidenceSupport.validate(symbolName, textRelativePc, backing.get());
        } else if (backing.isPresent()) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "providerSymbolEvidence");
        if ((textRelativePc.toBits() & 3L) != 0L || (imageOffset.toBits() & 3L) != 0L)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "codeRelationSymbolEvidence");
    }
}
