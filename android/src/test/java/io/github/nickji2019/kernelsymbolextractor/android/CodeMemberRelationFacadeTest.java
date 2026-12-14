package io.github.nickji2019.kernelsymbolextractor.android;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import io.github.nickji2019.kernelsymbolextractor.api.Arm64Image;
import io.github.nickji2019.kernelsymbolextractor.api.CodeMemberRelationQuery;
import io.github.nickji2019.kernelsymbolextractor.api.CodeMemberRelationReport;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import java.lang.reflect.ParameterizedType;
import org.junit.Test;

public final class CodeMemberRelationFacadeTest {
    @Test public void exposesOnlyTheAndroidDecoderBackedPreparedImageEntry() throws Exception {
        var method = AndroidKernelExtractors.class.getMethod("analyzeCodeMemberRelations",
                Arm64Image.class, CodeMemberRelationQuery.class);
        assertEquals(ExtractionOutcome.class, method.getReturnType());
        ParameterizedType outcome = (ParameterizedType) method.getGenericReturnType();
        assertArrayEquals(new java.lang.reflect.Type[] { CodeMemberRelationReport.class },
                outcome.getActualTypeArguments());
        assertArrayEquals(new Class<?>[] { Arm64Image.class, CodeMemberRelationQuery.class },
                method.getParameterTypes());
    }
}
