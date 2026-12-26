/*
 * Defines the ordered record protocol used to stream kernel evidence and fact outcomes.
 */

package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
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
    /** Checks that a fact ordinal and query are valid for a record. */
    private static void checkFact(int ordinal, FactQuery<?> query) {
        if (ordinal < 0) invalid("factOrdinal");
        ModelSupport.require(query, "query");
    }

    /** Throws when a record field violates its structural contract. */
    private static void invalid(String field) {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, field);
    }

    /** Marks the terminal record for one fact and its resolution state. */
    sealed interface FactEnd extends KernelRecord
            permits FactEnd.Value,
                    FactEnd.Missing,
                    FactEnd.Unavailable,
                    FactEnd.Failed,
                    FactEnd.Conflict,
                    FactEnd.Invalid,
                    FactEnd.Partial {
        /**
         * Returns the ordinal of the fact described by this terminal record.
         *
         * @return zero-based fact ordinal in the request
         */
        int factOrdinal();

        /**
         * Returns the query identifying the fact described by this record.
         *
         * @return fact query represented by the record
         */
        FactQuery<?> query();

        /**
         * Records the selected candidate and whether the requested verification policy was
         * satisfied.
         *
         * @param factOrdinal zero-based fact ordinal in the request
         * @param query fact query being evaluated
         * @param winner reference to the winning candidate
         * @param level verification level of the candidate
         * @param policySatisfied whether the verification policy is satisfied
         */
        record Value(
                int factOrdinal,
                FactQuery<?> query,
                CandidateRef winner,
                VerificationLevel level,
                boolean policySatisfied)
                implements FactEnd {
            /** Validates and stores a resolved fact candidate and its verification result. */
            public Value {
                checkFact(factOrdinal, query);
                ModelSupport.require(winner, "winner");
                ModelSupport.require(level, "level");
            }
        }

        /**
         * Records that no candidate was found for the fact.
         *
         * @param factOrdinal zero-based fact ordinal in the request
         * @param query fact query being evaluated
         */
        record Missing(int factOrdinal, FactQuery<?> query) implements FactEnd {
            /** Validates and stores a missing fact outcome. */
            public Missing {
                checkFact(factOrdinal, query);
            }
        }

        /**
         * Records that the fact could not be attempted because its source was unavailable.
         *
         * @param factOrdinal zero-based fact ordinal in the request
         * @param query fact query being evaluated
         */
        record Unavailable(int factOrdinal, FactQuery<?> query) implements FactEnd {
            /** Validates and stores an unavailable fact outcome. */
            public Unavailable {
                checkFact(factOrdinal, query);
            }
        }

        /**
         * Records that extraction of the fact failed.
         *
         * @param factOrdinal zero-based fact ordinal in the request
         * @param query fact query being evaluated
         */
        record Failed(int factOrdinal, FactQuery<?> query) implements FactEnd {
            /** Validates and stores a failed fact outcome. */
            public Failed {
                checkFact(factOrdinal, query);
            }
        }

        /**
         * Records that candidate evidence disagreed and no unique value could be selected.
         *
         * @param factOrdinal zero-based fact ordinal in the request
         * @param query fact query being evaluated
         */
        record Conflict(int factOrdinal, FactQuery<?> query) implements FactEnd {
            /** Validates and stores a conflict outcome for the fact. */
            public Conflict {
                checkFact(factOrdinal, query);
            }
        }

        /**
         * Records recovery candidates that remain unresolved and the reason the fact is partial.
         *
         * @param factOrdinal zero-based fact ordinal in the request
         * @param query fact query being evaluated
         * @param unresolvedRecoveryCandidates recovery candidates that remain unresolved
         * @param reason stable explanation code
         */
        record Partial(
                int factOrdinal,
                FactQuery<?> query,
                List<CandidateRef> unresolvedRecoveryCandidates,
                StableCode reason)
                implements FactEnd {
            /**
             * Validates and stores unresolved recovery references and their partial-result reason.
             */
            public Partial {
                checkFact(factOrdinal, query);
                unresolvedRecoveryCandidates =
                        ModelSupport.copyList(
                                unresolvedRecoveryCandidates, "unresolvedRecoveryCandidates");
                ModelSupport.require(reason, "reason");
            }
        }

        /**
         * Records an invalid fact and the number of invalidity reasons reported.
         *
         * @param factOrdinal zero-based fact ordinal in the request
         * @param query fact query being evaluated
         * @param reasonCount number of invalidity reasons
         */
        record Invalid(int factOrdinal, FactQuery<?> query, long reasonCount) implements FactEnd {
            /** Validates and stores an invalid fact outcome with a nonnegative reason count. */
            public Invalid {
                checkFact(factOrdinal, query);
                if (reasonCount < 1) invalid("reasonCount");
            }
        }
    }

    /**
     * Identifies a source by its provider and source ordinals.
     *
     * @param providerOrdinal zero-based provider ordinal in the scan
     * @param sourceOrdinal zero-based source ordinal within the provider
     */
    record SourceRef(int providerOrdinal, int sourceOrdinal) {
        /** Validates and stores a nonnegative provider and source reference. */
        public SourceRef {
            if (providerOrdinal < 0 || sourceOrdinal < 0) invalid("sourceRef");
        }
    }

    /**
     * Identifies a candidate by source, fact, probe and candidate ordinals.
     *
     * @param source source associated with the candidate
     * @param factOrdinal zero-based fact ordinal in the request
     * @param probeOrdinal zero-based probe ordinal for the fact
     * @param candidateOrdinal zero-based candidate ordinal within the probe
     */
    record CandidateRef(
            SourceRef source, int factOrdinal, int probeOrdinal, long candidateOrdinal) {
        /** Validates and stores the ordinals identifying one candidate. */
        public CandidateRef {
            ModelSupport.require(source, "source");
            if (factOrdinal < 0 || probeOrdinal < 0 || candidateOrdinal < 0)
                invalid("candidateRef");
        }
    }

    /**
     * Begins the record stream for a provider and identifies its kind.
     *
     * @param providerOrdinal zero-based provider ordinal in the scan
     * @param kind provider kind
     */
    record ProviderBegin(int providerOrdinal, ProviderKind kind) implements KernelRecord {
        /** Validates and stores a provider ordinal and kind. */
        public ProviderBegin {
            if (providerOrdinal < 0) invalid("providerOrdinal");
            ModelSupport.require(kind, "kind");
        }
    }

    /**
     * Begins the record stream for a source and identifies its provider-local reference and kind.
     *
     * @param source source associated with the record
     * @param kind source kind
     */
    record SourceBegin(SourceRef source, SourceKind kind) implements KernelRecord {
        /** Validates and stores the source reference and source kind. */
        public SourceBegin {
            ModelSupport.require(source, "source");
            ModelSupport.require(kind, "kind");
        }
    }

    /**
     * A tentative raw record; SourceEnd determines whether it remains valid.
     *
     * @param source source associated with the symbol match
     * @param record symbol record that matched
     */
    record SymbolMatch(SourceRef source, SymbolRecord record) implements KernelRecord {
        /** Records a matching symbol together with its query, evidence and address. */
        public SymbolMatch {
            ModelSupport.require(source, "source");
            ModelSupport.require(record, "record");
        }
    }

    /**
     * Records a scalar candidate value, the method that found it, and its source evidence.
     *
     * @param query fact query associated with the candidate
     * @param method evidence acquisition method
     * @param candidate candidate reference
     * @param value candidate fact value
     * @param location location of the evidence in its source
     */
    record ScalarCandidate(
            FactQuery<?> query,
            EvidenceMethod method,
            CandidateRef candidate,
            FactValue value,
            EvidenceLocation location)
            implements KernelRecord {
        /** Validates and stores scalar candidate details and their references. */
        public ScalarCandidate {
            ModelSupport.require(query, "query");
            ModelSupport.require(method, "method");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
            ModelSupport.require(candidate, "candidate");
            if (value instanceof FactValue.StructLayoutValue
                    || value instanceof FactValue.InitializedObjectValue) invalid("value");
        }
    }

    /**
     * A streamed layout candidate is tentative until every terminal and the outer outcome succeed.
     *
     * @param query structure layout query associated with the candidate
     * @param method evidence acquisition method
     * @param candidate candidate reference
     * @param location location of the evidence in its source
     */
    record LayoutCandidateBegin(
            FactQuery.StructLayout query,
            EvidenceMethod method,
            CandidateRef candidate,
            EvidenceLocation location)
            implements KernelRecord {
        /** Marks the beginning of a candidate's streamed structure layout. */
        public LayoutCandidateBegin {
            ModelSupport.require(query, "query");
            ModelSupport.require(method, "method");
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(location, "location");
        }
    }

    /**
     * Begins one structure type within the streamed layout candidate.
     *
     * @param candidate candidate reference
     * @param shape layout shape of the candidate type
     */
    record LayoutTypeBegin(CandidateRef candidate, LayoutShape shape) implements KernelRecord {
        /** Validates and stores the candidate reference and layout shape. */
        public LayoutTypeBegin {
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(shape, "shape");
        }
    }

    /**
     * Records a structure member's bit offset and width for the active layout candidate.
     *
     * @param candidate candidate reference
     * @param name member name
     * @param bitOffset member offset in bits from the start of the type
     * @param bitWidth member width in bits
     */
    record LayoutMember(CandidateRef candidate, String name, UInt64 bitOffset, int bitWidth)
            implements KernelRecord {
        /** Validates and stores a member name, bit offset and positive bit width. */
        public LayoutMember {
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(bitOffset, "bitOffset");
            if (name == null
                    || Long.compareUnsigned(bitOffset.toBits(), LayoutShape.U32_MAX) > 0
                    || bitWidth < 0
                    || bitWidth > 255) invalid("layoutMember");
        }
    }

    /**
     * Marks the end of one structure type in the streamed layout candidate.
     *
     * @param candidate candidate reference
     */
    record LayoutTypeEnd(CandidateRef candidate) implements KernelRecord {
        /** Validates the reference identifying the completed layout type. */
        public LayoutTypeEnd {
            ModelSupport.require(candidate, "candidate");
        }
    }

    /**
     * Marks the successful end of a streamed layout candidate.
     *
     * @param candidate candidate reference
     */
    record LayoutCandidateEnd(CandidateRef candidate) implements KernelRecord {
        /** Validates the reference identifying the completed layout candidate. */
        public LayoutCandidateEnd {
            ModelSupport.require(candidate, "candidate");
        }
    }

    /**
     * Marks a layout candidate as aborted with its stable failure reason.
     *
     * @param candidate candidate reference
     * @param reason stable explanation code for the aborted candidate
     */
    record LayoutCandidateAbort(CandidateRef candidate, StableCode reason) implements KernelRecord {
        /** Validates and stores the aborted candidate reference and reason. */
        public LayoutCandidateAbort {
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(reason, "reason");
        }
    }

    /**
     * Records a fact candidate, its evidence method, value, location and source reference.
     *
     * @param query fact query associated with the candidate
     * @param method evidence acquisition method
     * @param candidate candidate reference
     * @param value candidate fact value
     * @param location location of the evidence in its source
     */
    record FactCandidate(
            FactQuery<?> query,
            EvidenceMethod method,
            CandidateRef candidate,
            FactValue value,
            EvidenceLocation location)
            implements KernelRecord {
        /** Validates and stores fact candidate details and their references. */
        public FactCandidate {
            ModelSupport.require(query, "query");
            ModelSupport.require(method, "method");
            ModelSupport.require(candidate, "candidate");
            ModelSupport.require(value, "value");
            ModelSupport.require(location, "location");
        }
    }

    /**
     * Records a recovered fact candidate and the damage that qualifies its recovery.
     *
     * @param query fact query associated with the recovery candidate
     * @param method evidence acquisition method
     * @param candidate candidate reference
     * @param value recovered fact value
     * @param location location of the recovery evidence in its source
     * @param status recovery status of the candidate
     * @param damage observed damage associated with the recovery candidate
     */
    record RecoveryCandidate(
            FactQuery<?> query,
            EvidenceMethod method,
            CandidateRef candidate,
            FactValue value,
            EvidenceLocation location,
            RecoveryStatus status,
            DamageObservation damage)
            implements KernelRecord {
        /** Validates and stores recovery candidate details, status and damage evidence. */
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

    /**
     * Records the outcome of a source probe for a query, method and source.
     *
     * @param query fact query associated with the probe state
     * @param method evidence acquisition method
     * @param source source associated with the probe state
     * @param factOrdinal zero-based fact ordinal in the request
     * @param probeOrdinal zero-based probe ordinal for the fact
     * @param state probe state for this source and fact
     * @param reason stable explanation code for the probe state
     */
    record SourceProbeState(
            FactQuery<?> query,
            EvidenceMethod method,
            SourceRef source,
            int factOrdinal,
            int probeOrdinal,
            State state,
            StableCode reason)
            implements KernelRecord {
        /** Validates and stores a source probe state and its associated references. */
        public SourceProbeState {
            ModelSupport.require(query, "query");
            ModelSupport.require(method, "method");
            ModelSupport.require(source, "source");
            ModelSupport.require(state, "state");
            ModelSupport.require(reason, "reason");
            if (factOrdinal < 0 || probeOrdinal < 0) invalid("ordinal");
        }

        /** Names the possible terminal states of one source probe. */
        public enum State {
            /** The source probe found no candidate value for the fact. */
            MISS,
            /** The source probe could not evaluate the fact. */
            UNAVAILABLE,
            /** The source probe failed while evaluating the fact. */
            FAILED
        }
    }

    /**
     * Ends a source and reports its format, state, size, conversions, reason and damage
     * observations.
     *
     * @param source source associated with the end record
     * @param format detected artifact format
     * @param state terminal state of the source
     * @param sourceByteCount source artifact byte count
     * @param conversionSteps conversion steps applied to the source
     * @param reason stable explanation code for the source state
     * @param damageObservations damage observations for the source
     */
    record SourceEnd(
            SourceRef source,
            DetectedFormat format,
            SourceState state,
            UInt64 sourceByteCount,
            List<ArtifactConversionStep> conversionSteps,
            StableCode reason,
            List<DamageObservation> damageObservations)
            implements KernelRecord {
        /**
         * Creates a source-ending record with no damage observations.
         *
         * @param source source associated with the end record
         * @param format detected artifact format
         * @param state terminal state of the source
         * @param sourceByteCount source artifact byte count
         * @param conversionSteps conversion steps applied to the source
         * @param reason stable explanation code for the source state
         */
        public SourceEnd(
                SourceRef source,
                DetectedFormat format,
                SourceState state,
                UInt64 sourceByteCount,
                List<ArtifactConversionStep> conversionSteps,
                StableCode reason) {
            this(source, format, state, sourceByteCount, conversionSteps, reason, List.of());
        }

        /** Validates and stores all source-ending details and defensively copies its lists. */
        public SourceEnd {
            ModelSupport.require(source, "source");
            ModelSupport.require(format, "format");
            ModelSupport.require(state, "state");
            conversionSteps = ModelSupport.copyList(conversionSteps, "conversionSteps");
            damageObservations = ModelSupport.copyList(damageObservations, "damageObservations");
            ModelSupport.require(reason, "reason");
            if (sourceByteCount == null
                    && state != SourceState.READ_FAILED
                    && state != SourceState.DENIED) invalid("sourceByteCount");
            if (state == SourceState.EMPTY && sourceByteCount.toBits() != 0)
                invalid("sourceByteCount");
        }
    }

    /**
     * Ends a provider and reports whether processing completed or failed.
     *
     * @param providerOrdinal zero-based provider ordinal in the scan
     * @param terminal terminal state of the provider
     * @param reason stable explanation code for the provider state
     */
    record ProviderEnd(int providerOrdinal, ProviderTerminalState terminal, StableCode reason)
            implements KernelRecord {
        /** Validates and stores a provider terminal state and optional reason. */
        public ProviderEnd {
            if (providerOrdinal < 0) invalid("providerOrdinal");
            ModelSupport.require(terminal, "terminal");
            ModelSupport.require(reason, "reason");
        }
    }

    /**
     * Reports one stable reason why a fact was classified as invalid.
     *
     * @param factOrdinal zero-based fact ordinal in the request
     * @param query fact query associated with the invalidity reason
     * @param reason stable code describing an invalidity reason
     */
    record FactInvalidReason(int factOrdinal, FactQuery<?> query, StableCode reason)
            implements KernelRecord {
        /** Validates and stores a fact ordinal, query and stable invalidity reason. */
        public FactInvalidReason {
            if (factOrdinal < 0) invalid("factOrdinal");
            ModelSupport.require(query, "query");
            ModelSupport.require(reason, "reason");
        }
    }
}
