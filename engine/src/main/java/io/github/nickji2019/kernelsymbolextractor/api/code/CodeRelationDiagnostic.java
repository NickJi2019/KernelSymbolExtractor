package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Diagnostic with an optional Image-local instruction reference.
 * Check the relation status and usability first. For
 * {@link CodeRelationStatus#INSUFFICIENT_EVIDENCE}, use {@code code().value()}
 * to distinguish the following reasons.
 * <ul>
 *   <li>{@code code_member_relation.recipe_not_implemented} means this relation
 *       has no implementation. This takes precedence over unsupported bindings.</li>
 *   <li>{@code code_member_relation.symbol_binding_pending} means an implemented legacy relation
 *       does not accept its relation-scoped binding. COMM instead accepts its documented
 *       {@code TARGET} and {@code TEXT_ANCHOR} bindings. Bindings targeting another relation do
 *       not trigger it.</li>
 *   <li>{@code code_member_relation.comm_binding_invalid},
 *       {@code code_member_relation.comm_symbol_unresolved},
 *       {@code code_member_relation.comm_call_site_incomplete}, and
 *       {@code code_member_relation.comm_prefix_incomplete} identify COMM binding/provenance,
 *       symbol-coordinate, raw-call census, and target-prefix proof failures respectively.</li>
 *   <li>{@code code_member_relation.paired_window_conflict} means requested PID and TGID
 *       windows both resolved but did not identify the same canonical bounded function.</li>
 *   <li>{@code code_member_relation.incomplete} indicates insufficient observations.
 *       Earlier versions also used it for both capability limitations above.</li>
 *   <li>{@code code_member_relation.physical_site_conflict} means observations
 *       for one Image offset disagree about the PC, raw word, or typed decode.</li>
 *   <li>{@code code_member_relation.physical_evidence_not_independent} means
 *       the required roles only repeat one or more physical instruction sites
 *       and cannot form an independent evidence set.</li>
 * </ul>
 * Treat a generic or unknown code as unclassified. No code here establishes
 * member absence. The message is for display and may change independently.
 *
 * @param code stable diagnostic identifier
 * @param message human-readable detail
 * @param sourceReference optional source description
 * @param textRelativePc optional aligned instruction address relative to the text base
 * @param encodedWordLe optional instruction word, present only with an address
 */
public record CodeRelationDiagnostic(StableCode code, String message, String sourceReference,
        UInt64 textRelativePc, Integer encodedWordLe) {
    public CodeRelationDiagnostic {
        ModelSupport.require(code, "code");
        ModelSupport.requireSymbolText(message, "message");
        if (textRelativePc != null && (textRelativePc.toBits() & 3L) != 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "textRelativePc");
        if (encodedWordLe != null && textRelativePc == null)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "diagnosticWordReference");
    }
}
