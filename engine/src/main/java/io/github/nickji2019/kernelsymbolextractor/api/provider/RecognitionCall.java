/*
 * Describes a provider recognition request for BTF material or symbol input.
 */

package io.github.nickji2019.kernelsymbolextractor.api.provider;

import io.github.nickji2019.kernelsymbolextractor.api.btf.BtfMaterial;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;

import java.util.List;

/** One typed, blocking built-in provider invocation owned by a recognizer call. */
public sealed interface RecognitionCall permits RecognitionCall.Btf, RecognitionCall.Symbols {
    /**
     * Creates a BTF recognition request from its material list.
     *
     * @param materials BTF materials to recognize
     * @return BTF recognition call for the supplied materials
     */
    static Btf btf(List<BtfMaterial> materials) {
        return new Btf(materials);
    }

    /**
     * Creates a symbol recognition request for the supplied symbol input.
     *
     * @param input symbol input to recognize
     * @return symbol recognition call for the supplied input
     */
    static Symbols symbols(KernelSource input) {
        return new Symbols(input);
    }

    /**
     * Returns the provider kind represented by this recognition request.
     *
     * @return provider kind for the recognition call
     */
    ProviderKind kind();

    /**
     * Requests recognition of a list of BTF materials.
     *
     * @param materials BTF materials captured by this recognition call
     */
    record Btf(List<BtfMaterial> materials) implements RecognitionCall {
        /** Validates and stores the BTF materials to recognize. */
        public Btf {
            materials = ModelSupport.copyList(materials, "materials");
        }

        /**
         * Returns the BTF provider kind.
         *
         * @return provider kind for the recognition call
         */
        @Override
        public ProviderKind kind() {
            return ProviderKind.BTF;
        }
    }

    /**
     * Requests recognition of one symbol input.
     *
     * @param input symbol input captured by this recognition call
     */
    record Symbols(KernelSource input) implements RecognitionCall {
        /** Requires and stores the symbol input to recognize. */
        public Symbols {
            ModelSupport.require(input, "input");
        }

        /**
         * Returns the symbol provider kind.
         *
         * @return provider kind for the recognition call
         */
        @Override
        public ProviderKind kind() {
            return ProviderKind.SYMBOL;
        }
    }
}
