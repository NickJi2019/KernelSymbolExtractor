package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolAddressCoordinate;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolSource;

/**
 * Caller supplied same-Image symbol-role assertion. For {@link CodeMemberRelationId#COMM},
 * supported roles are {@code TARGET} with symbol {@code strscpy_pad} or {@code strncpy} and
 * {@code TEXT_ANCHOR} with symbol {@code _text}. The caller function is supplied through the
 * relation's {@link CodeFunctionWindow}; a binding cannot impersonate that caller role. An
 * explicit target is strict: analysis does not fall back to the other supported target name.
 * For {@link CodeMemberRelationId#PI_WAITERS}, the only supported binding is a caller-asserted
 * {@code TARGET=rb_erase} in text-relative or Image-offset coordinates, paired with a bounded
 * {@code rt_mutex_dequeue_pi} function window and a non-blank same-Image assertion. The binding
 * does not relax the PI_WAITERS address witness: its raw ADD-immediate must be unshifted
 * ({@code sh=0}) with fixed bit 23 clear.
 */
public record CodeSymbolBinding(CodeMemberRelationId relationId, String role, String symbolName,
        UInt64 address, SymbolAddressCoordinate addressCoordinate, SymbolSource source,
        boolean sameImageAsserted, java.util.Optional<SupportingFact<FactValue.AddressValue>> backing) {
    public CodeSymbolBinding(CodeMemberRelationId relationId, String role, String symbolName,
            UInt64 address, SymbolAddressCoordinate addressCoordinate, SymbolSource source, boolean sameImageAsserted) {
        this(relationId, role, symbolName, address, addressCoordinate, source, sameImageAsserted, java.util.Optional.empty());
    }
    public CodeSymbolBinding {
        ModelSupport.require(relationId, "relationId");
        ModelSupport.requireSymbolText(role, "role");
        ModelSupport.requireSymbolText(symbolName, "symbolName");
        ModelSupport.require(address, "address");
        ModelSupport.require(addressCoordinate, "addressCoordinate");
        ModelSupport.require(source, "source"); ModelSupport.require(backing, "backing");
        if (source == SymbolSource.PROVIDER_EVIDENCE) {
            if (addressCoordinate != SymbolAddressCoordinate.TEXT_RELATIVE || backing.isEmpty())
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "providerSymbolEvidence");
            CodeSymbolEvidenceSupport.validate(symbolName, address, backing.get());
        } else if (backing.isPresent()) throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "providerSymbolEvidence");
    }
}
