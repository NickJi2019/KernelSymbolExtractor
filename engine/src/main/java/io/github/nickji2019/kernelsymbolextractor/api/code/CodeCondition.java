package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.internal.ModelSupport;

/**
 * Width-qualified comparison. Signedness belongs to the operator, not the bit vector.
 * @param operator comparison operator
 * @param left left operand
 * @param right right operand
 * @since 1.1.0
 */
public record CodeCondition(Operator operator, CodeExpression left, CodeExpression right) {
    /** Comparison operations on equal-width operands. */
    public enum Operator {
        /** Equal bit patterns. */ EQUAL,
        /** Different bit patterns. */ NOT_EQUAL,
        /** Signed two's-complement less-than. */ SIGNED_LESS,
        /** Unsigned less-than. */ UNSIGNED_LESS
    }
    /** Validates the comparison operands. */
    public CodeCondition {
        ModelSupport.require(operator, "operator");
        CodeExpression.variables(left);
        CodeExpression.variables(right);
        if (left.width() != right.width())
            throw new ModelConstructionException(
                    ModelConstructionException.Reason.INVALID_VALUE, "conditionWidth");
    }
}
