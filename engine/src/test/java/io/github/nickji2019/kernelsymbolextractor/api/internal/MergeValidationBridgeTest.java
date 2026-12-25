package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactValueType;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProbeSpec;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderKind;
import io.github.nickji2019.kernelsymbolextractor.api.fact.ProviderTerminalState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.VerificationPolicy;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import java.util.List;
import java.util.concurrent.CancellationException;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class MergeValidationBridgeTest {
    private static final ExtractorBuildIdentity PRODUCER = new ExtractorBuildIdentity(
            DistributionKind.LOCAL, "test:extractor", "0.1.0", null, SourceTreeState.UNKNOWN);

    @Test void nullInputsKeepExistingInvalidResultsBeforeCheckingInterrupt() {
        Fixture fixture = fixture();
        Thread.currentThread().interrupt();
        try {
            assertEquals("request.invalid", MergeValidationBridge
                    .validateRequest(null, RequestContractValidator.REPORT_LIMITS).value());
            assertEquals("request.invalid", MergeValidationBridge.validateRequest(fixture.request(), null).value());
            assertFalse(MergeValidationBridge.validateProvider(null, fixture.provider()));
            assertFalse(MergeValidationBridge.validateProvider(fixture.request(), null));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test void validInputsCancelButLegacyValidatorEntryPointsKeepTheirOldBehavior() {
        Fixture fixture = fixture();
        Thread.currentThread().interrupt();
        try {
            assertThrows(CancellationException.class, () -> MergeValidationBridge
                    .validateRequest(fixture.request(), RequestContractValidator.REPORT_LIMITS));
            assertThrows(CancellationException.class, () -> MergeValidationBridge
                    .validateProvider(fixture.request(), fixture.provider()));
            assertNull(RequestContractValidator.validate(fixture.request(), RequestContractValidator.REPORT_LIMITS));
            assertFalse(ProviderReportContractValidator.valid(fixture.request(), fixture.provider()));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test void callbackOverloadsAreNotPublicCallables() {
        assertFalse(java.util.Arrays.stream(RequestContractValidator.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("validate")
                        && method.getParameterCount() == 3
                        && method.getParameterTypes()[2] == Runnable.class
                        && java.lang.reflect.Modifier.isPublic(method.getModifiers())));
        assertFalse(java.util.Arrays.stream(ProviderReportContractValidator.class.getDeclaredMethods())
                .anyMatch(method -> method.getName().equals("valid")
                        && method.getParameterCount() == 3
                        && method.getParameterTypes()[2] == Runnable.class
                        && java.lang.reflect.Modifier.isPublic(method.getModifiers())));
    }

    private static Fixture fixture() {
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        ProbeSpec.MemberOffset probe = new ProbeSpec.MemberOffset("task_struct", List.of("pid"));
        FactRequirement fact = new FactRequirement("fact.pid",
                new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER), true,
                List.of(probe), List.of(), policy);
        ExtractionRequestSet request = new ExtractionRequestSet(List.of(fact));
        ProviderReport provider = new ProviderReport(ProviderKind.BTF, ProviderTerminalState.COMPLETED,
                new StableCode("provider.ready"), PRODUCER, List.of(), List.of());
        return new Fixture(request, provider);
    }

    private record Fixture(ExtractionRequestSet request, ProviderReport provider) {}
}
