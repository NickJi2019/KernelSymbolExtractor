package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import java.util.List;

/**
 * Immutable instruction-level evidence supporting a task-relative member access.
 * For {@code task_prio.return_sub_immediate}, the chain is the physical source LDR W,
 * derived SUB W immediate, and unique reachable RET in increasing PC order; that ordering is
 * inspectable evidence, while path completeness remains owned by the producing analysis.
 * For the packed PID/TGID relation, each candidate contains exactly two READ4 observations.
 * Roles {@code task_pid.packed_unshifted_signed} and
 * {@code task_tgid.packed_shifted_zero_extended} identify the unshifted signed PID source and
 * the zero-extended TGID source shifted left by 32. Both observations carry the same physical-PC
 * ordered bounded site set for the packed and guard branches. That list lets callers inspect the
 * selected sites; it is not a replay of the complete CFG or of the producer's completeness gates.
 * A usable PI_WAITERS ADDRESS observation has width zero and an ordered ADD/BL selected chain.
 * The caller evidence and {@code ENTRY_X0@<pc>} identify the bounded function entry; certified
 * register-preserving prefix instructions may precede the selected ADD. An A64 64-bit
 * ADD-immediate with raw {@code sh=0}, fixed bit 23 clear,
 * {@code Rd=X1}, and {@code Rn=X0} produces X1 at the reported dynamic displacement, and BL
 * targets the bound same-Image {@code rb_erase}. It denotes the embedded {@code rb_root_cached}
 * base, not a node or cached-leftmost pointer.
 */
public record CodeAccessObservation(ResourceOrigin resourceOrigin, String functionName,
        String siteRole, UInt64 textRelativePc, UInt64 imageOffset, List<Integer> encodedWordsLe,
        List<Aarch64Instruction> instructionChain, String taskBaseOrigin,
        long effectiveDisplacement, int accessWidthBytes, Direction direction, String accessRole) {
    public enum Direction { READ, WRITE, READ_WRITE, ADDRESS }
    public CodeAccessObservation {
        ModelSupport.require(resourceOrigin, "resourceOrigin");
        ModelSupport.requireSymbolText(functionName, "functionName");
        ModelSupport.requireSymbolText(siteRole, "siteRole");
        ModelSupport.require(textRelativePc, "textRelativePc");
        ModelSupport.require(imageOffset, "imageOffset");
        encodedWordsLe = ModelSupport.copyList(encodedWordsLe, "encodedWordsLe");
        instructionChain = ModelSupport.copyList(instructionChain, "instructionChain");
        ModelSupport.requireSymbolText(taskBaseOrigin, "taskBaseOrigin");
        ModelSupport.require(direction, "direction");
        ModelSupport.requireSymbolText(accessRole, "accessRole");
        if ((textRelativePc.toBits() & 3L) != 0 || (imageOffset.toBits() & 3L) != 0
                || encodedWordsLe.size() != instructionChain.size()
                || instructionChain.isEmpty()
                || (direction == Direction.ADDRESS ? accessWidthBytes != 0 : accessWidthBytes <= 0))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "accessObservation");
    }
}
