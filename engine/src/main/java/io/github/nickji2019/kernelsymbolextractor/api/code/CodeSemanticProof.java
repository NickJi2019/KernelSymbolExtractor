package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import java.util.*;

/** Bounded relation witnesses, separate from coverage and the caller's verification policy. */
public record CodeSemanticProof(Status status, StableCode reason, Optional<UInt64> byteOffset,
        List<UInt64> returnSites, boolean coverageClosed, List<Witness> witnesses, List<Obligation> obligations) {
    public enum Status { SATISFIED, REFUTED, UNKNOWN }
    public record Witness(Map<OffsetVariable,UInt64> offsetBindings, List<UInt64> physicalSites,
                          Map<OffsetVariable,List<UInt64>> offsetBindingSites, Optional<Boolean> predicateValue) {
        public Witness(Map<OffsetVariable,UInt64> offsetBindings, List<UInt64> physicalSites,
                       Map<OffsetVariable,List<UInt64>> offsetBindingSites) {
            this(offsetBindings, physicalSites, offsetBindingSites, Optional.empty());
        }
        public Witness {
            ModelSupport.require(offsetBindings,"offsetBindings");ModelSupport.require(offsetBindingSites,"offsetBindingSites");
            ModelSupport.require(predicateValue,"predicateValue");
            LinkedHashMap<OffsetVariable,UInt64> bindings=new LinkedHashMap<>();
            offsetBindings.forEach((key,value)->bindings.put(ModelSupport.require(key,"variable"),ModelSupport.require(value,"binding")));
            offsetBindings=Collections.unmodifiableMap(bindings);
            physicalSites=sites(physicalSites);
            if(predicateValue.isEmpty() && bindings.isEmpty()
                    || predicateValue.equals(Optional.of(false)) && !bindings.isEmpty()
                    || bindings.size()>16 || physicalSites.isEmpty()
                    || !offsetBindingSites.keySet().equals(bindings.keySet())) invalid();
            LinkedHashMap<OffsetVariable,List<UInt64>> supports=new LinkedHashMap<>();
            for(var item:offsetBindingSites.entrySet()) {
                List<UInt64> values=sites(item.getValue());
                if(values.isEmpty() || !physicalSites.containsAll(values)) invalid();
                supports.put(item.getKey(),values);
            }
            offsetBindingSites=Collections.unmodifiableMap(supports);
        }
    }
    public record Obligation(CodeScope scope, String kind, Status status, boolean domainClosed, StableCode reason) {
        public Obligation {
            ModelSupport.require(scope,"scope");ModelSupport.requireString(kind,"kind");
            ModelSupport.require(status,"status");ModelSupport.require(reason,"reason");
            if(status==Status.REFUTED && !domainClosed) invalid();
        }
    }
    public CodeSemanticProof {
        ModelSupport.require(status,"status");ModelSupport.require(reason,"reason");ModelSupport.require(byteOffset,"byteOffset");
        returnSites=sites(returnSites);witnesses=ModelSupport.copyList(witnesses,"witnesses");
        obligations=ModelSupport.copyList(obligations,"obligations");
        if(witnesses.size()>128 || obligations.size()>32 || status==Status.SATISFIED && witnesses.isEmpty()
                || status==Status.UNKNOWN && !witnesses.isEmpty() || status==Status.REFUTED && !coverageClosed
                || status==Status.UNKNOWN && coverageClosed || byteOffset.isPresent() && witnesses.isEmpty()
                || coverageClosed && obligations.stream().anyMatch(o->!o.domainClosed())) invalid();
        if(!witnesses.isEmpty()) {
            Optional<Boolean> kind=witnesses.get(0).predicateValue();
            if(witnesses.stream().anyMatch(w->!w.predicateValue().equals(kind))
                    || status==Status.REFUTED && !kind.equals(Optional.of(false))
                    || status==Status.SATISFIED && kind.equals(Optional.of(false))
                    || kind.isPresent() && byteOffset.isPresent()) invalid();
        }
    }
    private static List<UInt64> sites(List<UInt64> sites) {
        List<UInt64> copy=ModelSupport.copyList(sites,"sites");
        if(copy.size()>4096 || new HashSet<>(copy).size()!=copy.size() || copy.stream().anyMatch(s->(s.toBits()&3)!=0)) invalid();
        return copy;
    }
    private static void invalid() {
        throw new ModelConstructionException(ModelConstructionException.Reason.INVALID_VALUE,"codeProof");
    }
}
