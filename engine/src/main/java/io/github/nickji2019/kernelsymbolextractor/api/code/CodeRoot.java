/*
 * Defines roots for values available to code-analysis relations.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Declared object origin. A pointer load denotes a definition, never the static image's initial
 * value.
 */
public sealed interface CodeRoot
        permits CodeRoot.Argument,
                CodeRoot.SystemRegister,
                CodeRoot.GlobalAddress,
                CodeRoot.PointerLoad {
    /**
     * Refers to a function argument by its zero-based index.
     *
     * @param index zero-based index
     */
    record Argument(int index) implements CodeRoot {
        /** Requires an argument index supported by the code analyzer. */
        public Argument {
            if (index < 0 || index > 7) invalid();
        }
    }

    /** Identifies system-register values that code rules may reference. */
    enum SystemRegister implements CodeRoot {
        /** The AArch64 {@code SP_EL0} system register value. */
        SP_EL0
    }

    /**
     * Refers to the address of a named global symbol.
     *
     * @param symbol symbol name
     */
    record GlobalAddress(String symbol) implements CodeRoot {
        /** Requires a valid symbol name. */
        public GlobalAddress {
            ModelSupport.requireSymbolText(symbol, "globalSymbol");
        }
    }

    /**
     * Loads a pointer from a parent root at a signed byte displacement.
     *
     * @param parent root value from which the pointer is loaded
     * @param byteDisplacement signed byte displacement from the parent pointer
     */
    record PointerLoad(CodeRoot parent, long byteDisplacement) implements CodeRoot {
        /** Requires a valid parent root. */
        public PointerLoad {
            ModelSupport.require(parent, "parent");
            if (byteDisplacement < 0) invalid();
            int depth = 1;
            for (CodeRoot r = parent; r instanceof PointerLoad p; r = p.parent())
                if (++depth > 8) invalid();
        }
    }

    /** Throws the standard invalid-root construction exception. */
    private static void invalid() {
        throw new ModelConstructionException(
                ModelConstructionException.Reason.INVALID_VALUE, "codeRoot");
    }
}
