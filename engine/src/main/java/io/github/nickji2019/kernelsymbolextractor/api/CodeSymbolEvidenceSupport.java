package io.github.nickji2019.kernelsymbolextractor.api;

/** Shared consistency check for a provider-backed, normalized symbol coordinate. */
final class CodeSymbolEvidenceSupport {
    private CodeSymbolEvidenceSupport() {}
    static void validate(String name, UInt64 relative, SupportingFact<FactValue.AddressValue> backing) {
        if (!(backing.query() instanceof FactQuery.SymbolLookup lookup)
                || !lookup.scope().equals(FactScope.kernelImage()) || !lookup.symbolName().equals(name)
                || lookup.addressSpace() != AddressSpace.TEXT_RELATIVE
                || !lookup.providers().allows(ProviderKind.SYMBOL) || !backing.result().usable()) invalid();
        ValueCandidate<FactValue.AddressValue> candidate = backing.result().candidates().get(0);
        if (candidate.value().addressSpace() != AddressSpace.TEXT_RELATIVE
                || !candidate.value().value().equals(relative) || candidate.evidence().isEmpty()) invalid();
        for (FactEvidence evidence : candidate.evidence())
            if (!(evidence instanceof CandidateEvidence) || evidence.providerKind() != ProviderKind.SYMBOL
                    || evidence.family() != EvidenceFamily.SYMBOL_TABLE
                    || evidence.source().providerAttempt().kind() != ProviderKind.SYMBOL
                    || evidence.source().state() != SourceState.READY
                    || !evidence.method().supports(backing.query())) invalid();
    }
    private static void invalid() {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "providerSymbolEvidence");
    }
}
