package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import org.junit.jupiter.api.Test;

final class CodeMemberRelationModelTest {
    @Test void queryDefensivelyCopiesRequestedRelationsAndBindingLists() {
        ArrayList<CodeSymbolBinding> bindings = new ArrayList<>();
        ArrayList<CodeFunctionWindow> windows = new ArrayList<>();
        var ids = EnumSet.of(CodeMemberRelationId.REAL_CRED, CodeMemberRelationId.CRED);
        CodeMemberRelationQuery query = new CodeMemberRelationQuery(UInt64.fromBits(0), ids,
                bindings, windows, "descriptive assertion");
        ids.clear();
        bindings.clear();
        windows.clear();
        assertEquals(2, query.relationIds().size());
        assertEquals(List.of(), query.symbolBindings());
        assertEquals(List.of(), query.functionWindows());
        assertThrows(UnsupportedOperationException.class,
                () -> query.relationIds().clear());
    }

    @Test void queryAndCoordinatesRejectMisalignmentAndNullContracts() {
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationQuery(
                UInt64.fromBits(2), EnumSet.of(CodeMemberRelationId.PID), List.of(), List.of(), null));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationQuery(
                UInt64.fromBits(0), null, List.of(), List.of(), null));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationQuery(
                UInt64.fromBits(0), EnumSet.of(CodeMemberRelationId.PID),
                java.util.Arrays.asList((CodeSymbolBinding) null),
                List.of(), null));
        assertThrows(ModelConstructionException.class, () -> new CodeFunctionWindow(
                CodeMemberRelationId.PID, "do_exit", UInt64.fromBits(4), UInt64.fromBits(4),
                SymbolAddressCoordinate.TEXT_RELATIVE));
    }

    @Test void resultCannotClaimUsabilityWithoutExactlyOneMatch() {
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.PID, CodeRelationStatus.INSUFFICIENT_EVIDENCE,
                List.of(), List.of(), true));
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.PID, CodeRelationStatus.MATCH, List.of(), List.of(), true));
        CodeMemberRelationCandidate unproved = new CodeMemberRelationCandidate("pid",
                UInt64.fromBits(1), CodeAccessShape.MEMBER_VALUE,
                new CodeNumericProof(false, true, true, true, List.of("do_exit")),
                CodeSemanticConfidence.HIGH, CodeRelationVerification.CODE_INFERRED, List.of());
        assertThrows(ModelConstructionException.class, () -> new CodeMemberRelationResult(
                CodeMemberRelationId.PID, CodeRelationStatus.MATCH, List.of(unproved), List.of(), true));
    }
}
