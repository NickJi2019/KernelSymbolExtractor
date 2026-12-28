package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * A lexically scoped, width-qualified value captured from an actual instruction event.
 * @param name identifier unique within its capture scope
 * @param width scalar width of the captured value
 * @since 1.1.0
 */
public record CodeCapture(String name, ScalarWidth width) {
    /** Validates the identifier and supported scalar width. */
    public CodeCapture {
        new OffsetVariable(name);
        ModelSupport.require(width, "width");
        CodeExpression.variables(new CodeExpression.Constant(width, 0));
    }
}
