package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;
import java.util.List;
import java.util.Objects;

public sealed interface ProbeSpec permits ProbeSpec.SymbolAddress, ProbeSpec.MemberOffset,
        ProbeSpec.BtfMemberOffset,
        ProbeSpec.BtfTypeSize, ProbeSpec.BtfEnumValue, ProbeSpec.DerivedExpression,
        ProbeSpec.BtfStructLayout, ProbeSpec.InitializedObject, ProbeSpec.SymbolNeighbor {

    record SymbolNeighbor(UInt64 target, AddressSpace space, SymbolNeighborDirection direction,
            SymbolFilter filter) implements ProbeSpec {
        public SymbolNeighbor {
            ModelSupport.require(target, "target");
            ModelSupport.require(space, "space");
            ModelSupport.require(direction, "direction");
            ModelSupport.require(filter, "filter");
        }
    }

    record BtfStructLayout(String typeName) implements ProbeSpec {
        public BtfStructLayout { ModelSupport.requireString(typeName, "typeName"); }
    }
    record InitializedObject(String symbolName, String typeName) implements ProbeSpec {
        public InitializedObject {
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.requireString(typeName, "typeName");
        }
    }

    /** Provider-neutral member offset; methods that can prove it opt in independently. */
    record MemberOffset(String typeName, List<String> memberPath) implements ProbeSpec {
        public MemberOffset {
            ModelSupport.requireString(typeName, "typeName");
            memberPath = ModelSupport.copyList(memberPath, "memberPath");
            if (memberPath.isEmpty()) throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "memberPath");
            memberPath.forEach(part -> ModelSupport.requireString(part, "memberPath"));
        }
    }

    final class SymbolAddress implements ProbeSpec {
        private final String symbolName;
        private final AddressSpace requestedSpace;
        private final SymbolFilter filter;
        public SymbolAddress(String symbolName, AddressSpace requestedSpace) {
            this(symbolName, requestedSpace, SymbolFilter.any());
        }
        public SymbolAddress(String symbolName, AddressSpace requestedSpace, SymbolFilter filter) {
            this.symbolName = ModelSupport.requireSymbolText(symbolName, "symbolName");
            this.requestedSpace = ModelSupport.require(requestedSpace, "requestedSpace");
            this.filter = ModelSupport.require(filter, "filter");
        }
        public String symbolName() { return symbolName; }
        public AddressSpace requestedSpace() { return requestedSpace; }
        public SymbolFilter filter() { return filter; }
        @Override public boolean equals(Object other) { return this == other || other instanceof SymbolAddress that && symbolName.equals(that.symbolName) && requestedSpace == that.requestedSpace && filter.equals(that.filter); }
        @Override public int hashCode() { return Objects.hash(symbolName, requestedSpace, filter); }
    }

    final class BtfMemberOffset implements ProbeSpec {
        private final String typeName;
        private final List<String> memberPath;
        public BtfMemberOffset(String typeName, List<String> memberPath) {
            this.typeName = ModelSupport.requireString(typeName, "typeName");
            this.memberPath = ModelSupport.copyList(memberPath, "memberPath");
        }
        public String typeName() { return typeName; }
        public List<String> memberPath() { return memberPath; }
        @Override public boolean equals(Object other) { return this == other || other instanceof BtfMemberOffset that && typeName.equals(that.typeName) && memberPath.equals(that.memberPath); }
        @Override public int hashCode() { return Objects.hash(typeName, memberPath); }
    }

    final class BtfTypeSize implements ProbeSpec {
        private final String typeName;
        public BtfTypeSize(String typeName) { this.typeName = ModelSupport.requireString(typeName, "typeName"); }
        public String typeName() { return typeName; }
        @Override public boolean equals(Object other) { return this == other || other instanceof BtfTypeSize that && typeName.equals(that.typeName); }
        @Override public int hashCode() { return Objects.hash(typeName); }
    }

    final class BtfEnumValue implements ProbeSpec {
        private final String typeName;
        private final String memberName;
        public BtfEnumValue(String typeName, String memberName) {
            this.typeName = ModelSupport.requireString(typeName, "typeName");
            this.memberName = ModelSupport.requireString(memberName, "memberName");
        }
        public String typeName() { return typeName; }
        public String memberName() { return memberName; }
        @Override public boolean equals(Object other) { return this == other || other instanceof BtfEnumValue that && typeName.equals(that.typeName) && memberName.equals(that.memberName); }
        @Override public int hashCode() { return Objects.hash(typeName, memberName); }
    }

    final class DerivedExpression implements ProbeSpec {
        private final CheckedExpression expression;
        public DerivedExpression(CheckedExpression expression) { this.expression = ModelSupport.require(expression, "expression"); }
        public CheckedExpression expression() { return expression; }
        @Override public boolean equals(Object other) { return this == other || other instanceof DerivedExpression that && expression.equals(that.expression); }
        @Override public int hashCode() { return Objects.hash(expression); }
    }
}
