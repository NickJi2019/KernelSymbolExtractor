package io.github.nickji2019.kernelsymbolextractor.api.code;

import io.github.nickji2019.kernelsymbolextractor.api.ModelConstructionException;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.resource.DetectedFormat;
import io.github.nickji2019.kernelsymbolextractor.api.resource.ResourceOrigin;
import io.github.nickji2019.kernelsymbolextractor.api.resource.SourceKind;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

final class CodeCallArgumentModelTest {
    private static final ResourceOrigin ORIGIN = new ResourceOrigin(
            () -> null, SourceKind.ARM64_IMAGE, DetectedFormat.ARM64_IMAGE,
            UInt64.fromBits(0), UInt64.fromBits(64), List.of(), List.of());

    @Test void candidateAndReportCopyInputsAndRequireOrderedUniqueSites() {
        var producers = new ArrayList<>(List.of(UInt64.fromBits(4)));
        var effects = new ArrayList<>(List.of(CodeCallArgumentEffect.MOVZ));
        var candidate = new CodeCallArgumentCandidate(UInt64.fromBits(0x8000000000000000L),
                CodeCallArgumentGrade.SITE_LOCAL_CONSTANT, producers, effects);
        producers.clear(); effects.clear();
        assertEquals(1, candidate.producerPcs().size());
        assertEquals(1, candidate.witness().size());
        var site = new CodeCallArgumentSite("caller", "target", UInt64.fromBits(8), UInt64.fromBits(32),
                CodeCallArgumentRegister.X0, CodeCallArgumentSiteState.UNRESOLVED, List.of(candidate),
                List.of(new CodeCallArgumentDiagnostic("all_paths_unproved", UInt64.fromBits(8), "local")));
        var sites = new ArrayList<>(List.of(site));
        var diagnostics = new ArrayList<CodeCallArgumentDiagnostic>();
        var report = new CodeCallArgumentReport(ORIGIN, UInt64.fromBits(0), CodeCallArgumentTerminal.PARTIAL,
                sites, diagnostics);
        sites.clear(); diagnostics.add(new CodeCallArgumentDiagnostic("later", null, "mutable input"));
        assertEquals(1, report.sites().size());
        assertTrue(report.diagnostics().isEmpty());
        assertThrows(ModelConstructionException.class, () -> new CodeCallArgumentReport(ORIGIN,
                UInt64.fromBits(0), CodeCallArgumentTerminal.COMPLETE, List.of(site), List.of()));
        assertThrows(ModelConstructionException.class, () -> new CodeCallArgumentReport(ORIGIN,
                UInt64.fromBits(0), CodeCallArgumentTerminal.PARTIAL, List.of(site, site), List.of()));
    }
}
