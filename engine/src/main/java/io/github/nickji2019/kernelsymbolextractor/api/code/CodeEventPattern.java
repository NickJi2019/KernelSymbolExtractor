/*
 * Describes a specific observable event pattern in analyzed machine code.
 */

package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** An event in a validated instruction's neutral semantics, not an assembly-text match. */
public sealed interface CodeEventPattern permits CodeEventPattern.SystemRegisterRead {
    /**
     * Matches reads of the specified system register.
     *
     * @param register system register
     */
    record SystemRegisterRead(CodeRoot.SystemRegister register) implements CodeEventPattern {
        /** Requires a system register to match. */
        public SystemRegisterRead {
            ModelSupport.require(register, "register");
        }
    }
}
