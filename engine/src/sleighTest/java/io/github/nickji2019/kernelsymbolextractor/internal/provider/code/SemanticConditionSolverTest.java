package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import static org.junit.jupiter.api.Assertions.*;
import java.lang.reflect.*;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Exercises captured Value graphs without decoder or corpus-dependent expected offsets. */
class SemanticConditionSolverTest {
    private static final Class<?> VALUE;
    private static final Class<? extends Enum> FORM;
    private static final Constructor<?> NODE;
    private static final Method FEASIBLE;
    private static final Field SESSION;
    private static final Object UNSAFE;
    private static final Method ALLOCATE;
    static {
        try {
            String base = SemanticPatternRuntime.class.getName();
            VALUE = Class.forName(base + "$Value");
            FORM = Class.forName(base + "$Form").asSubclass(Enum.class);
            NODE = VALUE.getDeclaredConstructors()[0]; NODE.setAccessible(true);
            FEASIBLE = SemanticPatternRuntime.class.getDeclaredMethod("feasible", Map.class); FEASIBLE.setAccessible(true);
            SESSION = SemanticPatternRuntime.class.getDeclaredField("session"); SESSION.setAccessible(true);
            Class<?> unsafe = Class.forName("sun.misc.Unsafe");
            Field singleton = unsafe.getDeclaredField("theUnsafe"); singleton.setAccessible(true);
            UNSAFE = singleton.get(null); ALLOCATE = unsafe.getMethod("allocateInstance", Class.class);
        } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
    }
    private Object n(String form, int width, long bits, Object a, Object b, long identity) throws Exception {
        return NODE.newInstance(Enum.valueOf(FORM, form), width, bits, a, b, identity, 0L, 1);
    }
    private Object n(String form, int width, long bits, Object a, Object b) throws Exception {
        return n(form, width, bits, a, b, 0);
    }
    private Object c(int width, long bits) throws Exception { return n("CONSTANT", width, bits, null, null); }
    private Object root(int width, long id) throws Exception { return n("ROOT", width, 0, null, null, id); }
    private Object sub(int width, Object a, Object b) throws Exception { return n("SUBTRACT", width, 0, a, b); }
    private Boolean solve(Map<Object, Boolean> conditions) throws Exception {
        Object runtime = ALLOCATE.invoke(UNSAFE, SemanticPatternRuntime.class);
        SESSION.set(runtime, new SemanticCodeSession(null));
        return solve(runtime, conditions);
    }
    private Boolean solve(Object runtime, Map<Object, Boolean> conditions) throws Exception {
        try { return (Boolean) FEASIBLE.invoke(runtime, conditions); }
        catch (InvocationTargetException e) {
            if (e.getCause() instanceof RuntimeException cause) throw cause;
            throw e;
        }
    }

    @Test
    void stateQuotaIsDiagnosticAndCancellationStillStopsProduction() throws Exception {
        var session = new SemanticCodeSession(null);
        Field states = SemanticCodeSession.class.getDeclaredField("states");
        states.setAccessible(true);
        states.setInt(session, SemanticCodeSession.STATE_LIMIT);
        if (SemanticCodeSession.DEBUG_LIMITS)
            assertEquals("code.budget_exhausted", assertThrows(SemanticCodeSession.Stop.class, session::stateChange).reason);
        else {
            session.stateChange();
            assertEquals(SemanticCodeSession.STATE_LIMIT + 1, states.getInt(session));
        }
        Thread.currentThread().interrupt();
        try { assertThrows(RuntimeException.class, session::expression); }
        finally { Thread.interrupted(); }
    }

    @Test
    void expressionDepthQuotaIsDiagnostic() throws Exception {
        Object runtime = ALLOCATE.invoke(UNSAFE, SemanticPatternRuntime.class);
        SESSION.set(runtime, new SemanticCodeSession(null));
        Object deep = NODE.newInstance(Enum.valueOf(FORM, "ROOT"), 8, 0L, null, null, 1L, 0L, 32);
        Method value = SemanticPatternRuntime.class.getDeclaredMethod("value", FORM, int.class,
                long.class, VALUE, VALUE, long.class, long.class);
        value.setAccessible(true);
        if (SemanticCodeSession.DEBUG_LIMITS) {
            var error = assertThrows(InvocationTargetException.class,
                    () -> value.invoke(runtime, Enum.valueOf(FORM, "ADD"), 8, 0L, deep, c(8, 1), 0L, 0L));
            assertEquals("code.expression_depth", assertInstanceOf(SemanticCodeSession.Stop.class, error.getCause()).reason);
        } else assertNotNull(value.invoke(runtime, Enum.valueOf(FORM, "ADD"), 8, 0L, deep, c(8, 1), 0L, 0L));
    }

    @Test
    void repeatedProofsReuseWorkButChangedConstraintsAndReadsDoNot() throws Exception {
        Object runtime = ALLOCATE.invoke(UNSAFE, SemanticPatternRuntime.class);
        var session = new SemanticCodeSession(null);
        SESSION.set(runtime, session);
        Field expressions = SemanticCodeSession.class.getDeclaredField("expressions");
        expressions.setAccessible(true);
        Object x = root(1, 1), y = root(1, 2);
        Object less = n("COMPARE", 1, 18, x, y);
        Map<Object, Boolean> query = new HashMap<>(Map.of(less, true));
        assertEquals(true, solve(runtime, query));
        int charged = expressions.getInt(session);
        assertTrue(charged > 0);
        assertEquals(true, solve(runtime, Map.of(n("COMPARE", 1, 18, root(1, 1), root(1, 2)), true)));
        assertEquals(charged, expressions.getInt(session));
        query.put(n("COMPARE", 1, 18, y, x), true);
        assertEquals(false, solve(runtime, query)); // SAT for a subset cannot answer its superset.
        query.clear(); query.put(less, true);
        assertEquals(true, solve(runtime, query)); // Insertion captured an immutable map.
        assertEquals(false, solve(runtime, Map.of(x, false, sub(1, x, c(1, 0)), true)));
        assertEquals(true, solve(runtime, Map.of(x, true, sub(1, x, c(1, 0)), true)));
        Object address = root(8, 8), a = n("LOAD", 1, 0, address, null, 1);
        Object b = n("LOAD", 1, 0, address, null, 2);
        assertEquals(false, solve(runtime, Map.of(n("COMPARE", 1, 18, a, a), true)));
        assertEquals(true, solve(runtime, Map.of(n("COMPARE", 1, 18, a, b), true)));
        assertEquals(false, solve(runtime, Map.of(n("COMPARE", 1, 18, c(1, 255), c(1, 0)), true)));
        assertEquals(true, solve(runtime, Map.of(n("COMPARE", 1, 18, c(2, 255), c(2, 256)), true)));
    }

    @Test
    void cachedProofRetainsPartitionBoundaryAndChecksCancellation() throws Exception {
        Object runtime = ALLOCATE.invoke(UNSAFE, SemanticPatternRuntime.class);
        SESSION.set(runtime, new SemanticCodeSession(null));
        var query = Map.of(n("COMPARE", 1, 18, root(1, 1), root(1, 2)), true);
        Method component = SemanticPatternRuntime.class.getDeclaredMethod("solveConditionComponent", Map.class, int[].class);
        component.setAccessible(true);
        int[] first = {0};
        assertEquals(true, component.invoke(runtime, query, first));
        assertTrue(first[0] > 0);
        assertEquals(true, component.invoke(runtime, query, new int[]{128 - first[0]}));
        if (SemanticCodeSession.DEBUG_LIMITS) {
            var error = assertThrows(InvocationTargetException.class,
                    () -> component.invoke(runtime, query, new int[]{129 - first[0]}));
            assertEquals("code.condition_budget", assertInstanceOf(SemanticCodeSession.Stop.class, error.getCause()).reason);
        } else assertEquals(true, component.invoke(runtime, query, new int[]{129 - first[0]}));
        Thread.currentThread().interrupt();
        try { assertThrows(InvocationTargetException.class, () -> component.invoke(runtime, query, new int[]{0})); }
        finally { Thread.interrupted(); }
    }

    @Test
    void witnessCacheAvoidsRepeatedRewritesAndDoesNotCacheAnAbortedProof() throws Exception {
        Object runtime = ALLOCATE.invoke(UNSAFE, SemanticPatternRuntime.class);
        var session = new SemanticCodeSession(null);
        SESSION.set(runtime, session);
        Field expressions = SemanticCodeSession.class.getDeclaredField("expressions");
        expressions.setAccessible(true);
        Object x = root(1, 1), y = root(1, 2);
        var query = Map.of(sub(1, x, sub(1, y, c(1, 1))), false);
        expressions.setInt(session, SemanticCodeSession.EXPRESSION_LIMIT);
        if (SemanticCodeSession.DEBUG_LIMITS)
            assertThrows(SemanticCodeSession.Stop.class, () -> solve(runtime, query));
        else {
            Thread.currentThread().interrupt();
            try { assertThrows(RuntimeException.class, () -> solve(runtime, query)); }
            finally { Thread.interrupted(); }
        }
        expressions.setInt(session, 0);
        assertEquals(true, solve(runtime, query));
        int charged = expressions.getInt(session);
        assertTrue(charged > 0);
        assertEquals(true, solve(runtime, query));
        assertEquals(charged, expressions.getInt(session));
        assertNotEquals(true, solve(runtime, Map.of(sub(1, x, sub(1, y, c(1, 1))), false,
                x, false, y, false)));
    }

    @Test
    void modularSubstitutionRetainsOtherConditionsAcrossWordWidths() throws Exception {
        for (int width : List.of(1, 2, 4, 8)) {
            long mask = width == 8 ? -1L : (1L << width * 8) - 1;
            Object x = root(width, 1), y = root(width, 2);
            Object rhs = sub(width, y, c(width, 1));
            assertEquals(true, solve(Map.of(sub(width, x, rhs), false)));
            assertEquals(true, solve(Map.of(sub(width, x, rhs), true)));
            assertEquals(true, solve(Map.of(sub(width, x, rhs), false,
                    sub(width, y, c(width, 0)), false, sub(width, x, c(width, mask)), false)));
            assertNotEquals(true, solve(Map.of(sub(width, x, rhs), false,
                    sub(width, y, c(width, 0)), false, sub(width, x, c(width, 0)), false)));
        }
    }

    @Test
    void independentDisjunctionsDoNotFormACartesianProductButBridgesStillCorrelate() throws Exception {
        Map<Object, Boolean> independent = new LinkedHashMap<>();
        List<Object> left = new ArrayList<>();
        for (int i = 0; i < 7; i++) {
            Object a = root(1, 2 * i + 1), b = root(1, 2 * i + 2);
            left.add(a); independent.put(sub(1, a, b), true);
        }
        assertEquals(true, solve(independent)); // 2^7 global alternatives, seven independent problems.
        for (int i = 1; i < left.size(); i++) independent.put(sub(1, left.get(0), left.get(i)), false);
        if (SemanticCodeSession.DEBUG_LIMITS) {
            var stop = assertThrows(SemanticCodeSession.Stop.class, () -> solve(independent));
            assertEquals("code.condition_budget", stop.reason);
        } else assertEquals(true, solve(independent)); // Production searches beyond64 connected alternatives.
        Object x = root(1, 21), y = root(1, 22), z = root(1, 23);
        assertEquals(false, solve(Map.of(sub(1, x, y), false, sub(1, y, z), false, sub(1, x, z), true)));
    }

    @Test
    void independentUnsatDominatesUnknownWithoutPromotingUnknownToSat() throws Exception {
        Object x = root(1, 1), y = root(1, 2), z = root(1, 3);
        Object unsupported = n("UNSIGNED_QUOTIENT", 1, 0, x, y);
        assertNull(solve(Map.of(unsupported, true, z, true)));
        assertEquals(false, solve(Map.of(unsupported, true, sub(1, z, z), true)));
    }

    @Test
    void signedExtensionAndShiftRangesAgreeWithExhaustiveByteArithmetic() throws Exception {
        Object x = root(1, 1);
        for (int offset : new int[]{0, 1, 128})
            for (int shift : new int[]{0, 2, 8, 15})
                for (int bound : new int[]{0, 1, 255, 32768, 65535}) {
                    Object difference = sub(1, x, c(1, offset));
                    Object shifted = n("SHIFT", 2, shift, n("SEXT", 2, 0, difference, null), null);
                    Object predicate = n("COMPARE", 1, 19, shifted, c(2, bound));
                    for (int input = 0; input < 256; input++) {
                        int signed = (byte) (input - offset);
                        int actual = (signed << shift) & 65535;
                        assertEquals(actual <= bound, solve(Map.of(predicate, true, sub(1, x, c(1, input)), false)),
                                offset+":"+shift+":"+bound+":"+input);
                    }
                }
    }

    @Test
    void signedWordExtensionShiftKeepsSignAndOverflowBoundaries() throws Exception {
        Object x = root(4, 1);
        for (int shift : new int[]{0, 2, 40, 63})
            for (long input : new long[]{0, 99, 100, 139, 140, 0x7fffffffL, 0x80000000L, 0xffffffffL})
                for (long bound : new long[]{0, 160, Long.MAX_VALUE, Long.MIN_VALUE, -1L}) {
                    Object shifted = n("SHIFT", 8, shift, n("SEXT", 8, 0, sub(4, x, c(4, 100)), null), null);
                    Object predicate = n("COMPARE", 1, 19, shifted, c(8, bound));
                    long actual = ((long) (int) (input - 100)) << shift;
                    assertEquals(Long.compareUnsigned(actual, bound) <= 0,
                            solve(Map.of(predicate, true, sub(4, x, c(4, input)), false)));
                }
    }

    @Test
    void unsuccessfulRestrictedWitnessIsUnknownNotUnsat() throws Exception {
        Object x = root(1, 1), y = root(1, 2), rhs = sub(1, y, c(1, 1));
        // x=0, y=4 satisfies x != y-1. Neither chosen flipped-bit substitution satisfies it.
        assertNull(solve(Map.of(sub(1, x, rhs), true, x, false, sub(1, y, c(1, 4)), false)));
    }

    @Test
    void chainedFreshReadRelationsPreservePackedConstraintsAndRejectContradictions() throws Exception {
        Object x = root(1, 1), y = root(1, 2), z = root(1, 3);
        Object packed = n("ADD", 1, 0, n("SHIFT", 1, 4, z, null), c(1, 16));
        Object masked = n("AND", 1, 0, y, c(1, 240));
        for (boolean unequal : List.of(false, true)) {
            Map<Object, Boolean> conditions = new LinkedHashMap<>();
            conditions.put(n("XOR", 1, 0, x, y), unequal);
            conditions.put(sub(1, masked, packed), false);
            conditions.put(n("AND", 1, 0, y, c(1, 15)), false);
            assertEquals(true, solve(conditions));
            // x=y=0 contradicts the disequality; z=0 contradicts y's packed equation.
            conditions.put(x, false); conditions.put(y, false); conditions.put(z, false);
            assertNotEquals(true, solve(conditions));
        }
    }

    @Test
    void expressionQuotaOnlyStopsExplicitDebugMode() throws Exception {
        Object runtime = ALLOCATE.invoke(UNSAFE, SemanticPatternRuntime.class);
        var session = new SemanticCodeSession(null);
        Field expressions = SemanticCodeSession.class.getDeclaredField("expressions");
        expressions.setAccessible(true);
        expressions.setInt(session, SemanticCodeSession.EXPRESSION_LIMIT);
        SESSION.set(runtime, session);
        Object x = root(1, 1), y = root(1, 2);
        var query = Map.of(sub(1, x, sub(1, y, c(1, 1))), false);
        if (SemanticCodeSession.DEBUG_LIMITS) {
            var error = assertThrows(InvocationTargetException.class, () -> FEASIBLE.invoke(runtime, query));
            var stop = assertInstanceOf(SemanticCodeSession.Stop.class, error.getCause());
            assertEquals("code.budget_exhausted", stop.reason);
        } else {
            assertEquals(true, FEASIBLE.invoke(runtime, query));
            assertTrue(expressions.getInt(session) > SemanticCodeSession.EXPRESSION_LIMIT);
        }
    }

    @Test
    void cyclicAndFreshReadCasesDoNotInventWitnesses() throws Exception {
        Object x = root(1, 1);
        Object shifted = n("SHIFT", 1, 1, x, null);
        assertNotEquals(true, solve(Map.of(sub(1, x, shifted), false, x, true)));
        Object address = root(8, 8);
        Object first = n("LOAD", 1, 0, address, null, 1);
        Object second = n("LOAD", 1, 0, address, null, 2);
        assertEquals(true, solve(Map.of(sub(1, first, sub(1, second, c(1, 1))), false,
                first, false, sub(1, second, c(1, 1)), false)));
        assertNotEquals(true, solve(Map.of(sub(1, first, sub(1, first, c(1, 1))), false)));
    }

    @Test
    void booleanMaskDoesNotTreatArbitraryByteAsBoolean() throws Exception {
        Object x = root(1, 1), y = root(1, 2);
        Object compare = n("COMPARE", 1, 17, x, y);
        Object wide = n("ZEXT", 4, 0, compare, null);
        Object condition = n("CONDITION", 1, 1, sub(4, wide, c(4, 0)), null);
        Object masked = n("AND", 4, 0, c(4, 1), n("ZEXT", 4, 0, condition, null));
        assertEquals(true, solve(Map.of(masked, true)));
        assertEquals(false, solve(Map.of(masked, true, compare, false)));
        Object byteMask = n("AND", 1, 0, x, c(1, 1));
        assertEquals(true, solve(Map.of(byteMask, false, sub(1, x, c(1, 2)), false)));
    }

    @Test
    void maskedSubstitutionAgreesWithExhaustiveByteAssignments() throws Exception {
        Object x = root(1, 1), y = root(1, 2);
        int proved = 0, satisfiable = 0, unsatisfiable = 0;
        for (int mask : new int[]{0, 0xff, 0xf0, 0xfc, 0x55, 0x80})
            for (int offset : new int[]{0, 4, 16, 252})
                for (int bound : new int[]{0, 1, 15, 63, 255})
                    for (int fixedY : new int[]{0, 1, 63, 255})
                      for (boolean unequal : List.of(false, true)) {
                        Object rhs = n("ADD", 1, 0, n("SHIFT", 1, 2, y, null), c(1, offset));
                        Object masked = n("AND", 1, 0, x, c(1, mask));
                        Map<Object, Boolean> query = Map.of(sub(1, masked, rhs), unequal,
                                n("COMPARE", 1, 19, x, c(1, bound)), true,
                                n("AND", 1, 0, x, c(1, 3)), false, sub(1, y, c(1, fixedY)), false);
                        boolean expected = false;
                        for (int a = 0; a <= bound && !expected; a++) if ((a & 3) == 0)
                            if (((a & mask) != ((fixedY * 4 + offset) & 255)) == unequal) expected = true;
                        if (expected) satisfiable++; else unsatisfiable++;
                        Boolean result = solve(query);
                        if (result != null) { assertEquals(expected, result,
                                mask+":"+offset+":"+bound+":"+fixedY+":"+unequal); proved++; }
                    }
        assertTrue(proved > 0, "Exercise actual definite answers, not just unknowns");
        assertTrue(satisfiable > 0 && unsatisfiable > 0, "Concrete oracle must include counterexamples");
    }
}
