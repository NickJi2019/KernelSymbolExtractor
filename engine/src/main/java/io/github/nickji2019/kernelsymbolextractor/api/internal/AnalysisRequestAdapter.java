package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;

/** Temporary conversion into the current provider request during migration. */
public final class AnalysisRequestAdapter {
    private AnalysisRequestAdapter() {}

    public static ExtractionRequestSet toLegacy(AnalysisRequest request) {
        return convert(request, false, null);
    }

    public static ExtractionRequestSet toLegacyInterruptibly(AnalysisRequest request) {
        return convert(request, true, null);
    }

    static ExtractionRequestSet toLegacyInterruptibly(AnalysisRequest request, Runnable checkpoint) {
        return convert(request, true, checkpoint);
    }

    private static ExtractionRequestSet convert(AnalysisRequest request, boolean interruptibly,
            Runnable checkpoint) {
        if (request == null) return null;
        checkInterrupted(interruptibly);
        ArrayList<FactRequirement> facts = new ArrayList<>();
        for (int queryIndex = 0; queryIndex < request.queries().size(); queryIndex++) {
            checkInterrupted(interruptibly);
            if (checkpoint != null) checkpoint.run();
            FactQuery<?> query = request.queries().get(queryIndex);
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
                probe = new ProbeSpec.SymbolAddress(symbol.symbolName(), symbol.addressSpace(), symbol.filter());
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
            facts.add(new FactRequirement(legacyHandle(queryIndex), type, true, List.of(probe), List.of(), verification));
        }
        ExtractionRequestSet converted = new ExtractionRequestSet(facts);
        checkInterrupted(interruptibly);
        return converted;
    }

    /** Ephemeral bridge key. It is scoped to this conversion and never exposed in the target report. */
    public static String legacyHandle(int queryIndex) {
        if (queryIndex < 0) throw new IllegalArgumentException("queryIndex");
        return "kse.internal.query." + queryIndex;
    }

    public static String legacyHandle(AnalysisRequest request, FactQuery<?> query) {
        for (int index = 0; index < request.queries().size(); index++)
            if (request.queries().get(index).equals(query)) return legacyHandle(index);
        throw new IllegalArgumentException("query is not part of request");
    }

    private static void checkInterrupted(boolean interruptibly) {
        if (interruptibly && Thread.currentThread().isInterrupted())
            throw new CancellationException("request conversion cancelled");
    }
}
