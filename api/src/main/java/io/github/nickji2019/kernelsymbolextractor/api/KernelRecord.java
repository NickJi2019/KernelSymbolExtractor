package io.github.nickji2019.kernelsymbolextractor.api;

import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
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

    record ScalarCandidate(String factKey, ProbeSpec probe, CandidateRef candidate,
            FactValue value, EvidenceLocation location) implements KernelRecord {
        public ScalarCandidate {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
            ModelSupport.require(candidate, "candidate");
            if (value instanceof FactValue.StructLayoutValue ||
                    value instanceof FactValue.InitializedObjectValue) invalid("value");
        }
    }

    /** A streamed layout candidate is tentative until every terminal and the outer outcome succeed. */
    record LayoutCandidateBegin(String factKey, ProbeSpec.BtfStructLayout probe,
            CandidateRef candidate, EvidenceLocation location) implements KernelRecord {
        public LayoutCandidateBegin {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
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

    record FactCandidate(String factKey, ProbeSpec probe, CandidateRef candidate,
            FactValue value, EvidenceLocation location) implements KernelRecord {
        public FactCandidate {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
        }
    }

    record SourceProbeState(String factKey, ProbeSpec probe, SourceRef source,
            int factOrdinal, int probeOrdinal, State state, StableCode reason) implements KernelRecord {
        public enum State { MISS, UNAVAILABLE, FAILED }
        public SourceProbeState {
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(probe, "probe");
            ModelSupport.require(source, "source");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
            if (factOrdinal < 0 || probeOrdinal < 0) invalid("ordinal");
        }
    }

    record SourceEnd(SourceRef source, DetectedFormat format, SourceState state,
            UInt64 sourceByteCount, List<ArtifactConversionStep> conversionSteps,
            StableCode reason) implements KernelRecord {
        public SourceEnd {
            ModelSupport.require(source, "source");
            ModelSupport.require(format, "format");
            ModelSupport.require(state, "state");
            conversionSteps = ModelSupport.copyList(conversionSteps, "conversionSteps");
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

    record FactInvalidReason(int factOrdinal, String factKey, StableCode reason) implements KernelRecord {
        public FactInvalidReason {
            if (factOrdinal < 0) invalid("factOrdinal");
            ModelSupport.requireFactKey(factKey, "factKey");
            ModelSupport.require(reason, "reason");
        }
    }

    sealed interface FactEnd extends KernelRecord permits FactEnd.Value, FactEnd.Missing,
            FactEnd.Unavailable, FactEnd.Failed, FactEnd.Conflict, FactEnd.Invalid {
        int factOrdinal();
        String factKey();

        record Value(int factOrdinal, String factKey, CandidateRef winner,
                VerificationLevel level, boolean policySatisfied) implements FactEnd {
            public Value {
                checkFact(factOrdinal, factKey);
                ModelSupport.require(winner, "winner");
                ModelSupport.require(level, "level");
            }
        }
        record Missing(int factOrdinal, String factKey) implements FactEnd {
            public Missing { checkFact(factOrdinal, factKey); }
        }
        record Unavailable(int factOrdinal, String factKey) implements FactEnd {
            public Unavailable { checkFact(factOrdinal, factKey); }
        }
        record Failed(int factOrdinal, String factKey) implements FactEnd {
            public Failed { checkFact(factOrdinal, factKey); }
        }
        record Conflict(int factOrdinal, String factKey) implements FactEnd {
            public Conflict { checkFact(factOrdinal, factKey); }
        }
        record Invalid(int factOrdinal, String factKey, long reasonCount) implements FactEnd {
            public Invalid {
                checkFact(factOrdinal, factKey);
                if (reasonCount < 1) invalid("reasonCount");
            }
        }
    }

    private static void checkFact(int ordinal, String key) {
        if (ordinal < 0) invalid("factOrdinal");
        ModelSupport.requireFactKey(key, "factKey");
    }

    private static void invalid(String field) {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, field);
    }
}
