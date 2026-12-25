package io.github.nickji2019.kernelsymbolextractor.api.code;



/** Additional semantic gates owned by the specialized builtin evaluator. */
public enum CodeProofObligation {
    RAW_TYPED_PARITY, REACHABLE_CONTROL_FLOW, VALUE_LINEAGE,
    ALL_NORMAL_RETURNS, SAME_PATH_ORDER, UNIQUE_PHYSICAL_SITE,
    NO_UNKNOWN_WRITES, TARGET_SYMBOL_BINDING, PAIRED_FUNCTION_AGREEMENT,
    PACKED_PEER_CORROBORATION, EXCLUSIVE_RETRY_COHERENCE
}
