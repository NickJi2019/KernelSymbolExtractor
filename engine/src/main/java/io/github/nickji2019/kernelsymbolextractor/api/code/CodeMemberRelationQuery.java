package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Immutable bounded request for Image-local task-member relations. {@code textImageOffset} is the
 * single unsigned mapping anchor from text-relative PCs to the selected prepared Image view; every
 * usable result projects this same value and the enclosing report checks it. Caller symbol assertions must
 * describe the same prepared Image and use a non-blank {@code sameImageAssertion}. COMM accepts a
 * bounded {@code bpf_get_current_comm} window plus optional {@code TARGET=strscpy_pad} or
 * {@code TARGET=strncpy} and {@code TEXT_ANCHOR=_text} bindings. Without an explicit target, the
 * bounded window must contain exactly one physical BL to one uniquely named embedded supported
 * target. Emitted evidence records whether coordinates came from this Image's embedded kallsyms
 * or from the caller assertion. PI_WAITERS accepts one bounded, text-relative
 * {@code rt_mutex_dequeue_pi} window and requires a same-Image caller assertion for the exact
 * text-relative or Image-offset {@code TARGET=rb_erase}; its candidate is the X1 member address
 * produced from the window's entry X0 task argument by an A64 64-bit ADD-immediate whose raw
 * encoding has {@code sh=0} and fixed bit 23 clear, not an rbtree node value. Shifted immediates
 * and encodings with bit 23 set are insufficient evidence for this MVP.
 *
 * @param textImageOffset unsigned mapping anchor from text-relative PCs to Image offsets
 * @param relationIds bounded requested relation identities
 * @param symbolBindings caller or embedded symbol bindings for the same Image
 * @param functionWindows bounded function windows
 * @param sameImageAssertion caller-owned assertion text when required by bindings
 */
public record CodeMemberRelationQuery(UInt64 textImageOffset,
        Set<CodeMemberRelationId> relationIds, List<CodeSymbolBinding> symbolBindings,
        List<CodeFunctionWindow> functionWindows, String sameImageAssertion) {
    public CodeMemberRelationQuery {
        ModelSupport.require(textImageOffset, "textImageOffset");
        if ((textImageOffset.toBits() & 3L) != 0L)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "textImageOffset");
        Set<CodeMemberRelationId> requested = ModelSupport.require(relationIds, "relationIds");
        HashSet<CodeMemberRelationId> copy = new HashSet<>();
        for (CodeMemberRelationId id : requested) {
            if (id == null) throw new ModelConstructionException(
                    ModelConstructionException.Reason.NULL_ELEMENT, "relationIds");
            copy.add(id);
        }
        relationIds = Collections.unmodifiableSet(copy);
        symbolBindings = ModelSupport.copyList(symbolBindings, "symbolBindings");
        functionWindows = ModelSupport.copyList(functionWindows, "functionWindows");
    }
}
