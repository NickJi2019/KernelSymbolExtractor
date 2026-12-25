package io.github.nickji2019.kernelsymbolextractor;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.ScalarWidth;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodePatterns;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRule;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRuleSet;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeRules;
import io.github.nickji2019.kernelsymbolextractor.api.code.MemberOffsetRule;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CodeRuleConfigurationTest {
    private static MemberOffsetRule rule(String member) {
        return CodeRules.memberOffset("node", member,
                CodePatterns.returnedLoad("node_length", CodePatterns.argument(3), ScalarWidth.U32));
    }
    @Test void configurationsReplaceAppendAndCanExplicitlyDisableRules() throws Exception {
        var custom = rule("length");
        assertEquals(List.of(custom), configured(KernelExtractors.withCodeRules(custom)).rules());
        assertTrue(configured(KernelExtractors.withCodeRules()).rules().isEmpty());
        var appended = configured(KernelExtractors.withCodeRules(CodeRules.builtin(), custom));
        var expected = new ArrayList<>(CodeRules.builtin().rules());
        expected.add(custom);
        assertEquals(expected, appended.rules());
        assertFalse(CodeRules.builtin().rules().isEmpty());
        assertFalse(AutoCloseable.class.isAssignableFrom(KernelExtractor.class));
    }
    @Test void configurationCopiesDescriptionsWithoutAcquiringAnInputOwner() throws Exception {
        var original = rule("length");
        CodeRule[] array = { original, original };
        var extractor = KernelExtractors.withCodeRules(array);
        array[0] = rule("other");
        assertEquals(List.of(original), configured(extractor).rules());
        var list = new ArrayList<CodeRule>(List.of(original));
        var set = new CodeRuleSet(list);
        list.clear();
        assertEquals(List.of(original), set.rules());
        assertThrows(UnsupportedOperationException.class, () -> set.rules().clear());
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.withCodeRules((CodeRule[]) null));
        assertThrows(ModelConstructionException.class, () -> KernelExtractors.withCodeRules((CodeRule) null));
    }
    @Test void equalDescriptionsDeduplicateWhileSameLabelsDoNotHideDifferentTargets() {
        var first = new MemberOffsetRule(rule("length").target(), rule("length").pattern(), Optional.of("label"));
        var second = new MemberOffsetRule(rule("other").target(), rule("other").pattern(), Optional.of("label"));
        assertEquals(List.of(first, second), new CodeRuleSet(List.of(first, first, second)).rules());
    }
    private static CodeRuleSet configured(KernelExtractor extractor) throws Exception {
        var field = KernelExtractor.class.getDeclaredField("rules");
        assertTrue(field.trySetAccessible());
        return (CodeRuleSet) field.get(extractor);
    }
}
