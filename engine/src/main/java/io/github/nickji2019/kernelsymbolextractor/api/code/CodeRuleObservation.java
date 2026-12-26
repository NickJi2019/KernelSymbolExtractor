package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.*;

/** Complete attempt record shared by all candidate witness selections from this rule. */
public record CodeRuleObservation(CodeRule rule, Terminal terminal, boolean complete,
        List<CodeWordRecord> instructions, List<SupportingFact<?>> dependencies,
        Optional<CodeAddressMapping> mapping, Optional<CodeSemanticProof> semanticProof) {
    public enum Terminal { MATCH, NO_MATCH, INCOMPLETE, FAILED, NO_INPUT, UNSUPPORTED }
    public CodeRuleObservation {
        ModelSupport.require(rule,"rule");ModelSupport.require(terminal,"terminal");
        instructions=ModelSupport.copyList(instructions,"instructions");dependencies=ModelSupport.copyList(dependencies,"dependencies");
        ModelSupport.require(mapping,"mapping");ModelSupport.require(semanticProof,"semanticProof");
        Set<UInt64> pcs=new HashSet<>();
        if(instructions.size()>4096) invalid();
        for(var word:instructions)
            if(!pcs.add(word.textRelativePc()) || mapping.isEmpty() || !mapping.get().maps(word)) invalid();
        if(complete && (terminal!=Terminal.MATCH && terminal!=Terminal.NO_MATCH
                || dependencies.stream().anyMatch(s->!s.result().complete()))) invalid();
        if(semanticProof.isPresent()) {
            var proof=semanticProof.get();
            if(mapping.isEmpty() || !pcs.containsAll(proof.returnSites()) || complete!=proof.coverageClosed()
                    || proof.status()==CodeSemanticProof.Status.SATISFIED && terminal!=Terminal.MATCH
                    || proof.status()==CodeSemanticProof.Status.REFUTED
                    && terminal!=(rule instanceof CodePredicateRule?Terminal.MATCH:Terminal.NO_MATCH)
                    || proof.status()==CodeSemanticProof.Status.UNKNOWN && terminal!=Terminal.INCOMPLETE && terminal!=Terminal.FAILED) invalid();
            if(rule instanceof MemberOffsetRule member) {
                Set<UInt64> values=new LinkedHashSet<>();
                for(var witness:proof.witnesses()) {
                    if(!pcs.containsAll(witness.physicalSites()) || witness.predicateValue().isPresent()
                            || !witness.offsetBindings().containsKey(member.output())) invalid();
                    values.add(witness.offsetBindings().get(member.output()));
                }
                Optional<UInt64> projected=values.size()==1?Optional.of(values.iterator().next()):Optional.empty();
                if(!proof.byteOffset().equals(projected)) invalid();
            } else {
                if(proof.byteOffset().isPresent()) invalid();
                if(proof.status()==CodeSemanticProof.Status.REFUTED
                        && (proof.witnesses().isEmpty() || instructions.isEmpty() || proof.obligations().isEmpty())) invalid();
                for(var witness:proof.witnesses()) {
                    if(!pcs.containsAll(witness.physicalSites()) || witness.predicateValue().isEmpty()) invalid();
                    if(!witness.predicateValue().get() && (!complete || !witness.physicalSites().containsAll(pcs))) invalid();
                }
            }
        } else if(terminal==Terminal.MATCH || terminal==Terminal.NO_MATCH) invalid();
    }
    private static void invalid() {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,"codeObservation");
    }
}
