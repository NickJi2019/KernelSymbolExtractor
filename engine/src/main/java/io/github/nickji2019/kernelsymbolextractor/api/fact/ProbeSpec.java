/*
 * Defines the provider-level operation needed to probe a fact.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolFilter;
import io.github.nickji2019.kernelsymbolextractor.api.symbol.SymbolNeighborDirection;

import java.util.List;

/** Represents a requestable symbol, BTF, or derived-expression probe. */
public sealed interface ProbeSpec
        permits ProbeSpec.SymbolAddress,
                ProbeSpec.MemberOffset,
                ProbeSpec.BtfMemberOffset,
                ProbeSpec.BtfTypeSize,
                ProbeSpec.BtfEnumValue,
                ProbeSpec.DerivedExpression,
                ProbeSpec.BtfStructLayout,
                ProbeSpec.InitializedObject,
                ProbeSpec.SymbolNeighbor {

    /**
     * Requests the closest symbol to a target in a chosen direction.
     *
     * @param target target address
     * @param space address space
     * @param direction neighbor direction
     * @param filter symbol filter
     */
    record SymbolNeighbor(
            UInt64 target,
            AddressSpace space,
            SymbolNeighborDirection direction,
            SymbolFilter filter)
            implements ProbeSpec {
        /** Validates target, space, direction, and symbol filter. */
        public SymbolNeighbor {
            ModelSupport.require(target, "target");
            ModelSupport.require(space, "space");
            ModelSupport.require(direction, "direction");
            ModelSupport.require(filter, "filter");
        }
    }

    /**
     * Requests the layout of a BTF structure by type name.
     *
     * @param typeName type name
     */
    record BtfStructLayout(String typeName) implements ProbeSpec {
        /** Requires a nonblank structure type name. */
        public BtfStructLayout {
            ModelSupport.requireString(typeName, "typeName");
        }
    }

    /**
     * Requests decoding an initialized object by symbol and type.
     *
     * @param symbolName symbol name
     * @param typeName type name
     */
    record InitializedObject(String symbolName, String typeName) implements ProbeSpec {
        /** Requires nonblank symbol and type names. */
        public InitializedObject {
            ModelSupport.requireString(symbolName, "symbolName");
            ModelSupport.requireString(typeName, "typeName");
        }
    }

    /**
     * Provider-neutral member offset; methods that can prove it opt in independently.
     *
     * @param typeName type name
     * @param memberPath member path from the containing type
     */
    record MemberOffset(String typeName, List<String> memberPath) implements ProbeSpec {
        /** Validates and stores member-offset probe parameters. */
        public MemberOffset {
            ModelSupport.requireString(typeName, "typeName");
            memberPath = ModelSupport.copyList(memberPath, "memberPath");
            if (memberPath.isEmpty())
                throw new ModelConstructionException(
                        ModelConstructionException.Reason.INVALID_VALUE, "memberPath");
            memberPath.forEach(part -> ModelSupport.requireString(part, "memberPath"));
        }
    }

    /**
     * Requests a symbol address in a specified coordinate space.
     *
     * @param symbolName symbol name
     * @param requestedSpace requested address space
     * @param filter symbol filter
     */
    record SymbolAddress(String symbolName, AddressSpace requestedSpace, SymbolFilter filter)
            implements ProbeSpec {
        /**
         * Creates a symbol-address probe with any symbol category.
         *
         * @param symbolName symbol name
         * @param requestedSpace requested address space
         */
        public SymbolAddress(String symbolName, AddressSpace requestedSpace) {
            this(symbolName, requestedSpace, SymbolFilter.any());
        }

        /**
         * Validates and stores a symbol-address probe and filter.
         *
         * @param symbolName symbol name
         * @param requestedSpace requested address space
         * @param filter symbol filter
         */
        public SymbolAddress(String symbolName, AddressSpace requestedSpace, SymbolFilter filter) {
            this.symbolName = ModelSupport.requireSymbolText(symbolName, "symbolName");
            this.requestedSpace = ModelSupport.require(requestedSpace, "requestedSpace");
            this.filter = ModelSupport.require(filter, "filter");
        }

        /**
         * Compares symbol-address probes by their parameters.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof SymbolAddress that
                            && symbolName.equals(that.symbolName)
                            && requestedSpace == that.requestedSpace
                            && filter.equals(that.filter);
        }
    }

    /**
     * Requests a BTF member offset along a named member path.
     *
     * @param typeName type name
     * @param memberPath member path from the containing type
     */
    record BtfMemberOffset(String typeName, List<String> memberPath) implements ProbeSpec {
        /**
         * Validates the type name and copies the member path.
         *
         * @param typeName type name
         * @param memberPath member path from the containing type
         */
        public BtfMemberOffset(String typeName, List<String> memberPath) {
            this.typeName = ModelSupport.requireString(typeName, "typeName");
            this.memberPath = ModelSupport.copyList(memberPath, "memberPath");
        }

        /**
         * Compares BTF member-offset probes by type and path.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof BtfMemberOffset that
                            && typeName.equals(that.typeName)
                            && memberPath.equals(that.memberPath);
        }
    }

    /**
     * Requests the size of a named BTF type.
     *
     * @param typeName type name
     */
    record BtfTypeSize(String typeName) implements ProbeSpec {
        /**
         * Requires a nonblank type name.
         *
         * @param typeName type name
         */
        public BtfTypeSize(String typeName) {
            this.typeName = ModelSupport.requireString(typeName, "typeName");
        }

        /**
         * Compares BTF type-size probes by type name.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof BtfTypeSize that && typeName.equals(that.typeName);
        }
    }

    /**
     * Requests one named enum member's value from BTF.
     *
     * @param typeName type name
     * @param memberName member name
     */
    record BtfEnumValue(String typeName, String memberName) implements ProbeSpec {
        /**
         * Requires nonblank type and member names.
         *
         * @param typeName type name
         * @param memberName member name
         */
        public BtfEnumValue(String typeName, String memberName) {
            this.typeName = ModelSupport.requireString(typeName, "typeName");
            this.memberName = ModelSupport.requireString(memberName, "memberName");
        }

        /**
         * Compares BTF enum probes by type and member names.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof BtfEnumValue that
                            && typeName.equals(that.typeName)
                            && memberName.equals(that.memberName);
        }
    }

    /**
     * Requests evaluation of a checked derived expression.
     *
     * @param expression checked expression
     */
    record DerivedExpression(CheckedExpression expression) implements ProbeSpec {
        /**
         * Requires a non-null checked expression.
         *
         * @param expression checked expression
         */
        public DerivedExpression(CheckedExpression expression) {
            this.expression = ModelSupport.require(expression, "expression");
        }

        /**
         * Compares derived-expression probes by expression content.
         *
         * @param other object to compare
         * @return whether this value is equal to the specified object
         */
        @Override
        public boolean equals(Object other) {
            return this == other
                    || other instanceof DerivedExpression that
                            && expression.equals(that.expression);
        }
    }
}
