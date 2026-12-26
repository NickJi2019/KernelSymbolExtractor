package io.github.nickji2019.kernelsymbolextractor.sample.android;

import org.junit.Test;

public final class CodeBackendInstrumentedTest {
    @Test public void shrunkProductionBackendExtractsThreeFieldsRepeatedly() {
        CodeBackendSmoke.verify(); CodeBackendSmoke.verify();
    }
}
