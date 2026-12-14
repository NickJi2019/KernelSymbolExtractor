package io.github.nickji2019.kernelsymbolextractor.api;

import java.util.List;

/** Immutable instruction-level evidence supporting a task-relative member access. */
public record CodeAccessObservation(ResourceOrigin resourceOrigin, String functionName,
        String siteRole, UInt64 textRelativePc, UInt64 imageOffset, List<Integer> encodedWordsLe,
        List<Aarch64Instruction> instructionChain, String taskBaseOrigin,
        long effectiveDisplacement, int accessWidthBytes, Direction direction, String accessRole) {
    public enum Direction { READ, WRITE, READ_WRITE }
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
                || instructionChain.isEmpty() || accessWidthBytes <= 0)
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                    "accessObservation");
    }
}
