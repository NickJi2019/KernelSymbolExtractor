/*
 * Checks stack-safe equality and hashing for deeply shared checked expressions.
 */

package io.github.nickji2019.kernelsymbolextractor.api.fact;

import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Exercises iterative value semantics for deeply shared expression graphs. */
final class CheckedExpressionScaleTest {
    /** Verifies that deep shared expression equality and hashing are iterative. */
    @Test
    void deepSharedExpressionEqualityAndHashingAreIterative() {
        CheckedExpression shared = new CheckedExpression.Reference("base");
        CheckedExpression first = new CheckedExpression.Add(shared, shared);
        CheckedExpression second =
                new CheckedExpression.Add(
                        new CheckedExpression.Reference("base"),
                        new CheckedExpression.Reference("base"));
        for (int depth = 0; depth < 20_000; depth++) {
            first = new CheckedExpression.ShiftLeft(first, 1);
            second = new CheckedExpression.ShiftLeft(second, 1);
        }

        assertEquals(first, second);
        assertEquals(first.hashCode(), second.hashCode());
        Set<CheckedExpression> expressions = new HashSet<>();
        expressions.add(first);
        assertTrue(expressions.contains(second));
    }
}
