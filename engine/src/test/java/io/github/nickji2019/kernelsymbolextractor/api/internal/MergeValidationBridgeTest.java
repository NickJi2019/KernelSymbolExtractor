/*
 * Tests merge validation behavior through its internal bridge, including cancellation and API
 * visibility.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

import io.github.nickji2019.kernelsymbolextractor.api.DistributionKind;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractorBuildIdentity;
import io.github.nickji2019.kernelsymbolextractor.api.OffsetBase;
import io.github.nickji2019.kernelsymbolextractor.api.SourceTreeState;
import io.github.nickji2019.kernelsymbolextractor.api.fact.*;
import io.github.nickji2019.kernelsymbolextractor.api.id.StableCode;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ExtractionRequestSet;
import io.github.nickji2019.kernelsymbolextractor.api.probe.FactRequirement;
import io.github.nickji2019.kernelsymbolextractor.api.probe.ProviderReport;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.CancellationException;

import static org.junit.jupiter.api.Assertions.*;

/** Checks the bridge's validation and cancellation rules for merge requests. */
final class MergeValidationBridgeTest {
    private static final ExtractorBuildIdentity PRODUCER =
            new ExtractorBuildIdentity(
                    DistributionKind.LOCAL,
                    "test:extractor",
                    "0.1.0",
                    null,
                    SourceTreeState.UNKNOWN);

    /** Creates valid request and provider report inputs for bridge tests. */
    private static Fixture fixture() {
        VerificationPolicy policy = new VerificationPolicy.RequireIndependentFamilies(1);
        ProbeSpec.MemberOffset probe = new ProbeSpec.MemberOffset("task_struct", List.of("pid"));
        FactRequirement fact =
                new FactRequirement(
                        "fact.pid",
                        new FactValueType.OffsetType(OffsetBase.STRUCT_MEMBER),
                        true,
                        List.of(probe),
                        List.of(),
                        policy);
        ExtractionRequestSet request = new ExtractionRequestSet(List.of(fact));
        ProviderReport provider =
                new ProviderReport(
                        ProviderKind.BTF,
                        ProviderTerminalState.COMPLETED,
                        new StableCode("provider.ready"),
                        PRODUCER,
                        List.of(),
                        List.of());
        return new Fixture(request, provider);
    }

    /** Verifies null inputs retain their invalid results even when the thread is interrupted. */
    @Test
    void nullInputsKeepExistingInvalidResultsBeforeCheckingInterrupt() {
        Fixture fixture = fixture();
        Thread.currentThread().interrupt();
        try {
            assertEquals(
                    "request.invalid",
                    MergeValidationBridge.validateRequest(
                                    null, RequestContractValidator.REPORT_LIMITS)
                            .value());
            assertEquals(
                    "request.invalid",
                    MergeValidationBridge.validateRequest(fixture.request(), null).value());
            assertFalse(MergeValidationBridge.validateProvider(null, fixture.provider()));
            assertFalse(MergeValidationBridge.validateProvider(fixture.request(), null));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    /**
     * Verifies valid requests observe cancellation while legacy validator entry points retain their
     * prior behavior.
     */
    @Test
    void validInputsCancelButLegacyValidatorEntryPointsKeepTheirOldBehavior() {
        Fixture fixture = fixture();
        Thread.currentThread().interrupt();
        try {
            assertThrows(
                    CancellationException.class,
                    () ->
                            MergeValidationBridge.validateRequest(
                                    fixture.request(), RequestContractValidator.REPORT_LIMITS));
            assertThrows(
                    CancellationException.class,
                    () ->
                            MergeValidationBridge.validateProvider(
                                    fixture.request(), fixture.provider()));
            assertNull(
                    RequestContractValidator.validate(
                            fixture.request(), RequestContractValidator.REPORT_LIMITS));
            assertFalse(
                    ProviderReportContractValidator.valid(fixture.request(), fixture.provider()));
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    /** Verifies callback-taking bridge overloads are not exposed as public callables. */
    @Test
    void callbackOverloadsAreNotPublicCallables() {
        assertFalse(
                java.util.Arrays.stream(RequestContractValidator.class.getDeclaredMethods())
                        .anyMatch(
                                method ->
                                        method.getName().equals("validate")
                                                && method.getParameterCount() == 3
                                                && method.getParameterTypes()[2] == Runnable.class
                                                && java.lang.reflect.Modifier.isPublic(
                                                        method.getModifiers())));
        assertFalse(
                java.util.Arrays.stream(ProviderReportContractValidator.class.getDeclaredMethods())
                        .anyMatch(
                                method ->
                                        method.getName().equals("valid")
                                                && method.getParameterCount() == 3
                                                && method.getParameterTypes()[2] == Runnable.class
                                                && java.lang.reflect.Modifier.isPublic(
                                                        method.getModifiers())));
    }

    /** Groups the request and provider report used by a bridge test. */
    private record Fixture(ExtractionRequestSet request, ProviderReport provider) {}
}
