package io.github.nickji2019.kernelsymbolextractor.api;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

final class CheckedExpressionScaleTest {
    @Test void deepSharedExpressionEqualityAndHashingAreIterative() {
        CheckedExpression shared = new CheckedExpression.Reference("base");
        CheckedExpression first = new CheckedExpression.Add(shared, shared);
        CheckedExpression second = new CheckedExpression.Add(
                new CheckedExpression.Reference("base"), new CheckedExpression.Reference("base"));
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
