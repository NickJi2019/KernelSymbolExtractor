package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

public record CodeCallArgumentCandidate(UInt64 rawValue, CodeCallArgumentGrade grade,
        List<UInt64> producerPcs, List<CodeCallArgumentEffect> witness) {
    public CodeCallArgumentCandidate {
        ModelSupport.require(rawValue, "rawValue"); ModelSupport.require(grade, "grade");
        producerPcs = ModelSupport.copyList(producerPcs, "producerPcs");
        witness = ModelSupport.copyList(witness, "witness");
        UInt64 previous = null;
        java.util.HashSet<UInt64> unique = new java.util.HashSet<>();
        for (UInt64 pc : producerPcs) {
            if (!unique.add(pc) || previous != null && previous.compareTo(pc) >= 0)
                throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,
                        "producerOrder");
            previous = pc;
        }
    }
}
