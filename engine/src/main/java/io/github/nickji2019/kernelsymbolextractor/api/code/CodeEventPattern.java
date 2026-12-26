package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/** An event in a validated instruction's neutral semantics, not an assembly-text match. */
public sealed interface CodeEventPattern permits CodeEventPattern.SystemRegisterRead {
    record SystemRegisterRead(CodeRoot.SystemRegister register) implements CodeEventPattern {
        public SystemRegisterRead { ModelSupport.require(register, "register"); }
    }
}
