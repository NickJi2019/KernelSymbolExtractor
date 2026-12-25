package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.fact.SupportingFact;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.List;

/** Typed description and bounded instruction/dependency evidence for one rule execution. */
public record CodeRuleObservation(CodeRule rule, Terminal terminal, boolean complete,
        List<CodeWordRecord> instructions, List<SupportingFact<?>> dependencies,
        java.util.Optional<CodeMemberRelationResult> builtinProof,
        java.util.Optional<CodeAddressMapping> mapping) {
    public CodeRuleObservation(CodeRule rule, Terminal terminal, boolean complete,
            List<CodeWordRecord> instructions, List<SupportingFact<?>> dependencies) {
        this(rule, terminal, complete, instructions, dependencies, java.util.Optional.empty(), java.util.Optional.empty());
    }
    public CodeRuleObservation(CodeRule rule, Terminal terminal, boolean complete,
            List<CodeWordRecord> instructions, List<SupportingFact<?>> dependencies,
            java.util.Optional<CodeMemberRelationResult> builtinProof) {
        this(rule, terminal, complete, instructions, dependencies, builtinProof, java.util.Optional.empty());
    }
    public enum Terminal { MATCH, NO_MATCH, INCOMPLETE, UNSUPPORTED, NO_INPUT }
    public CodeRuleObservation {
        ModelSupport.require(mapping, "mapping");
        ModelSupport.require(builtinProof, "builtinProof");
        if (builtinProof.isPresent() && (!(rule instanceof BuiltinCodeRule builtin)
                || builtinProof.get().id() != builtin.relation()))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "builtinProof");
        ModelSupport.require(rule, "rule"); ModelSupport.require(terminal, "terminal");
        instructions = ModelSupport.copyList(instructions, "instructions");
        dependencies = ModelSupport.copyList(dependencies, "dependencies");
        if (mapping.isPresent()) for (CodeWordRecord instruction : instructions)
            if (!mapping.get().maps(instruction)) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "codeMapping");
        if (builtinProof.isPresent()) for (CodeMemberRelationCandidate candidate : builtinProof.get().candidates())
            for (CodeRelationSymbolEvidence symbol : candidate.symbolEvidence())
                if (symbol.backing().isPresent() && !dependencies.contains(symbol.backing().get()))
                    throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "builtinDependencies");
        if (complete && (terminal == Terminal.INCOMPLETE || terminal == Terminal.UNSUPPORTED || terminal == Terminal.NO_INPUT))
            throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE, "terminal");
    }
    public boolean builtin() { return rule instanceof BuiltinCodeRule; }
}
