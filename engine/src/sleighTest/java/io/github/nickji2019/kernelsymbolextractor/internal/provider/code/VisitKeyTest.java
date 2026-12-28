package io.github.nickji2019.kernelsymbolextractor.internal.provider.code;

import static org.junit.jupiter.api.Assertions.*;
import io.github.nickji2019.kernelsymbolextractor.internal.decoder.InstructionSemantics;
import java.lang.reflect.*;
import java.util.*;
import org.junit.jupiter.api.Test;

/** Canonical read identities and condition relevance are semantic, not allocation details. */
class VisitKeyTest {
    private final Class<?> runtime = SemanticPatternRuntime.class;
    private final Class<?> value = Class.forName(runtime.getName() + "$Value");
    private final Class<?> state = Class.forName(runtime.getName() + "$State");
    private final Class<? extends Enum> form = Class.forName(runtime.getName() + "$Form").asSubclass(Enum.class);
    private final Object evaluator;
    private final Object unknown;
    VisitKeyTest() throws Exception {
        Class<?> unsafe = Class.forName("sun.misc.Unsafe");
        Field singleton = unsafe.getDeclaredField("theUnsafe"); singleton.setAccessible(true);
        evaluator = unsafe.getMethod("allocateInstance", Class.class).invoke(singleton.get(null), runtime);
        for (String name : List.of("canonicalValues", "conditionFacts")) {
            Field field = runtime.getDeclaredField(name); field.setAccessible(true); field.set(evaluator, new WeakHashMap<>());
        }
        Field field = runtime.getDeclaredField("UNKNOWN"); field.setAccessible(true); unknown = field.get(null);
    }
    private Object node(String kind, int width, long bits, Object a, Object b, long identity) throws Exception {
        Constructor<?> constructor = value.getDeclaredConstructors()[0]; constructor.setAccessible(true);
        return constructor.newInstance(Enum.valueOf(form, kind), width, bits, a, b, identity, 0L, 2);
    }
    private Object get(Object object, String name) throws Exception {
        Field field = object.getClass().getDeclaredField(name); field.setAccessible(true); return field.get(object);
    }
    private Object keys(List<Object> registers, Map<Object, Boolean> conditions) throws Exception {
        Class<?> capture = Class.forName(runtime.getName() + "$CaptureState");
        Field empty = capture.getDeclaredField("EMPTY"); empty.setAccessible(true);
        Constructor<?> constructor = state.getDeclaredConstructors()[0]; constructor.setAccessible(true);
        Object input = constructor.newInstance(0L, registers, conditions, Map.of(), List.of(), Set.of(),
                unknown, false, empty.get(null), null, null);
        Method method = runtime.getDeclaredMethod("visitKeys", state, Set.class); method.setAccessible(true);
        return method.invoke(evaluator, input, Set.of());
    }
    private Object different(Object a, Object b) throws Exception {
        return node("COMPARE", 1, InstructionSemantics.Kind.NOT_EQUAL.ordinal(), a, b, 0);
    }
    private long rightReadForLeft(Map<?, ?> conditions, long left) throws Exception {
        for (Object condition : conditions.keySet())
            if ((long) get(get(condition, "a"), "identity") == left)
                return (long) get(get(condition, "b"), "identity");
        throw new AssertionError("missing normalized comparison");
    }
    @Test void transitiveConditionsDoNotPolluteThePrunedKeysReadNames() throws Exception {
        Object root = node("ROOT", 8, 0, null, null, 0);
        Object a = node("LOAD", 4, 0, root, null, 100);
        Object x = node("LOAD", 4, 0, root, null, 200);
        Object y = node("LOAD", 4, 0, root, null, 300);
        Object b = node("LOAD", 4, 0, root, null, 900);
        Object z = node("LOAD", 4, 0, root, null, 1000);
        var conditions = new LinkedHashMap<Object, Boolean>();
        conditions.put(different(a, x), true); conditions.put(different(x, y), true); conditions.put(different(b, z), true);
        Object pair = keys(List.of(a, b), conditions);
        Object full = get(pair, "invariant"), pruned = get(pair, "pruning");
        Map<?, ?> all = (Map<?, ?>) get(full, "conditions"), direct = (Map<?, ?>) get(pruned, "conditions");
        assertEquals(3, all.size()); assertEquals(2, direct.size());
        assertEquals(5, rightReadForLeft(all, 2)); assertEquals(4, rightReadForLeft(direct, 2));
        assertEquals(get(full, "registers"), get(pruned, "registers"));
        var reversed = new LinkedHashMap<Object, Boolean>();
        var entries = new ArrayList<>(conditions.entrySet()); Collections.reverse(entries);
        entries.forEach(e -> reversed.put(e.getKey(), e.getValue()));
        assertEquals(pair, keys(List.of(a, b), reversed));
    }
    @Test void unsupportedConditionStaysInInvariantAndPolarityIsMemoizedSeparately() throws Exception {
        Method method = runtime.getDeclaredMethod("conditionFacts", value, boolean.class); method.setAccessible(true);
        Object yes = method.invoke(evaluator, unknown, true);
        assertEquals(Boolean.FALSE, get(yes, "supportsTrue"));
        assertNull(get(yes, "supportsFalse"));
        assertSame(yes, method.invoke(evaluator, unknown, true));
        Object no = method.invoke(evaluator, unknown, false);
        assertEquals(Boolean.FALSE, get(no, "supportsTrue")); assertEquals(Boolean.FALSE, get(no, "supportsFalse"));
        Object pair = keys(List.of(), Map.of(unknown, true));
        assertEquals(1, ((Map<?, ?>) get(get(pair, "invariant"), "conditions")).size());
        assertTrue(((Map<?, ?>) get(get(pair, "pruning"), "conditions")).isEmpty());
    }
}
