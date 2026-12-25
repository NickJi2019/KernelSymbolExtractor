package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationQuery;
import io.github.nickji2019.kernelsymbolextractor.api.code.CodeMemberRelationReport;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import java.lang.reflect.ParameterizedType;
import org.junit.Test;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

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
