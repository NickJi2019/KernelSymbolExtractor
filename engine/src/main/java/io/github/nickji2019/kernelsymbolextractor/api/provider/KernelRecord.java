package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeWordRecord;
import io.github.nickji2019.kernelsymbolextractor.api.fact.DamageObservation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceLocation;
import io.github.nickji2019.kernelsymbolextractor.api.fact.EvidenceMethod;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValue;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutMember;
import io.github.nickji2019.kernelsymbolextractor.api.fact.LayoutShape;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.RecoveryStatus;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationLevel;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ArtifactConversionStep;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceState;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolRecord;
import java.util.List;

/** One immutable item in a blocking extraction stream. Other record kinds may be added later. */
public interface KernelRecord {
    record SourceRef(int providerOrdinal, int sourceOrdinal) {
        public SourceRef {
            if (providerOrdinal < 0 || sourceOrdinal < 0) invalid("sourceRef");
        }
    }

    record CandidateRef(SourceRef source, int factOrdinal, int probeOrdinal, long candidateOrdinal) {
        public CandidateRef {
            ModelSupport.require(source, "source");
            if (factOrdinal < 0 || probeOrdinal < 0 || candidateOrdinal < 0) invalid("candidateRef");
        }
    }

    record ProviderBegin(int providerOrdinal, ProviderKind kind) implements KernelRecord {
        public ProviderBegin {
            if (providerOrdinal < 0) invalid("providerOrdinal");
            ModelSupport.require(kind, "kind");
        }
    }

    record SourceBegin(SourceRef source, SourceKind kind) implements KernelRecord {
        public SourceBegin {
            ModelSupport.require(source, "source");
            ModelSupport.require(kind, "kind");
        }
    }

    /** A tentative raw record; SourceEnd determines whether it remains valid. */
    record SymbolMatch(SourceRef source, SymbolRecord record) implements KernelRecord {
        public SymbolMatch {
            ModelSupport.require(source, "source");
            ModelSupport.require(record, "record");
        }
    }

    /** Tentative until SourceEnd is READY and the outer outcome is Completed. */
    record CodeWord(SourceRef source, CodeWordRecord record) implements KernelRecord {
        public CodeWord {
            ModelSupport.require(source, "source");
            ModelSupport.require(record, "record");
        }
    }

    record ScalarCandidate(FactQuery<?> query, EvidenceMethod method, CandidateRef candidate,
            FactValue value, EvidenceLocation location) implements KernelRecord {
        public ScalarCandidate {
            ModelSupport.require(query, "query");
            ModelSupport.require(method, "method");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
            ModelSupport.require(candidate, "candidate");
            if (value instanceof FactValue.StructLayoutValue ||
                    value instanceof FactValue.InitializedObjectValue) invalid("value");
        }
    }

    /** A streamed layout candidate is tentative until every terminal and the outer outcome succeed. */
    record LayoutCandidateBegin(FactQuery.StructLayout query, EvidenceMethod method,
            CandidateRef candidate, EvidenceLocation location) implements KernelRecord {
        public LayoutCandidateBegin {
            ModelSupport.require(query, "query");
            ModelSupport.require(method, "method");
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(location, "location");
        }
    }

    record LayoutTypeBegin(CandidateRef candidate, LayoutShape shape) implements KernelRecord {
        public LayoutTypeBegin {
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(shape, "shape");
        }
    }

    record LayoutMember(CandidateRef candidate, String name, UInt64 bitOffset,
            int bitWidth) implements KernelRecord {
        public LayoutMember {
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(bitOffset, "bitOffset");
            if (name == null || Long.compareUnsigned(bitOffset.toBits(), LayoutShape.U32_MAX) > 0
                    || bitWidth < 0 || bitWidth > 255) invalid("layoutMember");
        }
    }

    record LayoutTypeEnd(CandidateRef candidate) implements KernelRecord {
        public LayoutTypeEnd { ModelSupport.require(candidate, "candidate"); }
    }

    record LayoutCandidateEnd(CandidateRef candidate) implements KernelRecord {
        public LayoutCandidateEnd { ModelSupport.require(candidate, "candidate"); }
    }

    record LayoutCandidateAbort(CandidateRef candidate, StableCode reason) implements KernelRecord {
        public LayoutCandidateAbort {
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(reason, "reason");
        }
    }

    record FactCandidate(FactQuery<?> query, EvidenceMethod method, CandidateRef candidate,
            FactValue value, EvidenceLocation location) implements KernelRecord {
        public FactCandidate {
            ModelSupport.require(query, "query");
            ModelSupport.require(method, "method");
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
        }
    }


    record RecoveryCandidate(FactQuery<?> query, EvidenceMethod method, CandidateRef candidate,
            FactValue value, EvidenceLocation location, RecoveryStatus status,
            DamageObservation damage) implements KernelRecord {
        public RecoveryCandidate {
            ModelSupport.require(query, "query");
            ModelSupport.require(method, "method");
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
            ModelSupport.require(status, "status");
            ModelSupport.require(damage, "damage");
            if (!query.valueClass().isInstance(value) || method.providerKind() != ProviderKind.BTF)
                invalid("recoveryCandidate");
        }
    }

    record SourceProbeState(FactQuery<?> query, EvidenceMethod method, SourceRef source,
            int factOrdinal, int probeOrdinal, State state, StableCode reason) implements KernelRecord {
        public enum State { MISS, UNAVAILABLE, FAILED }
        public SourceProbeState {
            ModelSupport.require(query, "query");
            ModelSupport.require(method, "method");
            ModelSupport.require(source, "source");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
            if (factOrdinal < 0 || probeOrdinal < 0) invalid("ordinal");
        }
    }

    record SourceEnd(SourceRef source, DetectedFormat format, SourceState state,
            UInt64 sourceByteCount, List<ArtifactConversionStep> conversionSteps,
            StableCode reason, List<DamageObservation> damageObservations) implements KernelRecord {
        public SourceEnd(SourceRef source, DetectedFormat format, SourceState state,
                UInt64 sourceByteCount, List<ArtifactConversionStep> conversionSteps,
                StableCode reason) {
            this(source, format, state, sourceByteCount, conversionSteps, reason, List.of());
        }
        public SourceEnd {
            ModelSupport.require(source, "source");
            ModelSupport.require(format, "format");
            ModelSupport.require(state, "state");
            conversionSteps = ModelSupport.copyList(conversionSteps, "conversionSteps");
            damageObservations = ModelSupport.copyList(damageObservations, "damageObservations");
            ModelSupport.require(reason, "reason");
            if (sourceByteCount == null && state != SourceState.READ_FAILED && state != SourceState.DENIED)
                invalid("sourceByteCount");
            if (state == SourceState.EMPTY && sourceByteCount.toBits() != 0) invalid("sourceByteCount");
        }
    }

    record ProviderEnd(int providerOrdinal, ProviderTerminalState terminal,
            StableCode reason) implements KernelRecord {
        public ProviderEnd {
            if (providerOrdinal < 0) invalid("providerOrdinal");
            ModelSupport.require(terminal, "terminal");
            ModelSupport.require(reason, "reason");
        }
    }

    record FactInvalidReason(int factOrdinal, FactQuery<?> query, StableCode reason) implements KernelRecord {
        public FactInvalidReason {
            if (factOrdinal < 0) invalid("factOrdinal");
            ModelSupport.require(query, "query");
            ModelSupport.require(reason, "reason");
        }
    }

    sealed interface FactEnd extends KernelRecord permits FactEnd.Value, FactEnd.Missing,
            FactEnd.Unavailable, FactEnd.Failed, FactEnd.Conflict, FactEnd.Invalid, FactEnd.Partial {
        int factOrdinal();
        FactQuery<?> query();

        record Value(int factOrdinal, FactQuery<?> query, CandidateRef winner,
                VerificationLevel level, boolean policySatisfied) implements FactEnd {
            public Value {
                checkFact(factOrdinal, query);
                ModelSupport.require(winner, "winner");
                ModelSupport.require(level, "level");
            }
        }
        record Missing(int factOrdinal, FactQuery<?> query) implements FactEnd {
            public Missing { checkFact(factOrdinal, query); }
        }
        record Unavailable(int factOrdinal, FactQuery<?> query) implements FactEnd {
            public Unavailable { checkFact(factOrdinal, query); }
        }
        record Failed(int factOrdinal, FactQuery<?> query) implements FactEnd {
            public Failed { checkFact(factOrdinal, query); }
        }
        record Conflict(int factOrdinal, FactQuery<?> query) implements FactEnd {
            public Conflict { checkFact(factOrdinal, query); }
        }
        record Partial(int factOrdinal, FactQuery<?> query,
                List<CandidateRef> unresolvedRecoveryCandidates, StableCode reason) implements FactEnd {
            public Partial {
                checkFact(factOrdinal, query);
                unresolvedRecoveryCandidates = ModelSupport.copyList(
                        unresolvedRecoveryCandidates, "unresolvedRecoveryCandidates");
                ModelSupport.require(reason, "reason");
            }
        }
        record Invalid(int factOrdinal, FactQuery<?> query, long reasonCount) implements FactEnd {
            public Invalid {
                checkFact(factOrdinal, query);
                if (reasonCount < 1) invalid("reasonCount");
            }
        }
    }

    private static void checkFact(int ordinal, FactQuery<?> query) {
        if (ordinal < 0) invalid("factOrdinal");
        ModelSupport.require(query, "query");
    }

    private static void invalid(String field) {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }
}
