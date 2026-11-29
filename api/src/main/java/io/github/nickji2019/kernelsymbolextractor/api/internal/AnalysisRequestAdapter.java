package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.*;
import java.util.ArrayList;
import java.util.List;

/** Temporary conversion into the current provider request during migration. */
public final class AnalysisRequestAdapter {
    private AnalysisRequestAdapter() {}

    public static ExtractionRequestSet toLegacy(AnalysisRequest request) {
        if (request == null) return null;
        ArrayList<FactRequirement> facts = new ArrayList<>();
        for (FactQuery<?> query : request.queries()) {
            FactValueType type;
            ProbeSpec probe;
            VerificationPolicy verification;
            if (query instanceof FactQuery.MemberOffset member) {
                type = new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER);
                probe = new ProbeSpec.MemberOffset(member.typeName(), member.memberPath());
                verification = member.verification();
            } else if (query instanceof FactQuery.TypeSize size) {
                type = new FactValueType.OffsetType(OffsetBase.TYPE_SIZE);
                probe = new ProbeSpec.BtfTypeSize(size.typeName());
                verification = size.verification();
            } else if (query instanceof FactQuery.StructLayout layout) {
                type = new FactValueType.StructLayoutType();
                probe = new ProbeSpec.BtfStructLayout(layout.typeName());
                verification = layout.verification();
            } else if (query instanceof FactQuery.EnumValue value) {
                type = FactValueType.SignedType.instance();
                probe = new ProbeSpec.BtfEnumValue(value.typeName(), value.memberName());
                verification = value.verification();
            } else if (query instanceof FactQuery.SymbolLookup symbol) {
                type = new FactValueType.AddressType(symbol.addressSpace());
                probe = new ProbeSpec.SymbolAddress(symbol.symbolName(), symbol.addressSpace(),
                        symbol.filter());
                verification = symbol.verification();
            } else if (query instanceof FactQuery.SymbolNeighbor neighbor) {
                type = new FactValueType.SymbolNeighborType();
                probe = new ProbeSpec.SymbolNeighbor(neighbor.target(), neighbor.addressSpace(),
                        neighbor.direction(), neighbor.filter());
                verification = neighbor.verification();
            } else if (query instanceof FactQuery.InitializedObject object) {
                type = new FactValueType.InitializedObjectType();
                probe = new ProbeSpec.InitializedObject(object.symbolName(), object.typeName());
                verification = object.verification();
            } else throw new IllegalStateException("Unknown fact query");
            facts.add(new FactRequirement(query.key(), type, true, List.of(probe), List.of(), verification));
        }
        return new ExtractionRequestSet(facts);
    }
}
