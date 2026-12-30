/*
 * Demonstrates querying type information from a kernel artifact.
 */

package example;

import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelResources;
import io.github.nickji2019.kernelsymbolextractor.api.AddressSpace;
import io.github.nickji2019.kernelsymbolextractor.api.ExtractionOutcome;
import io.github.nickji2019.kernelsymbolextractor.api.UInt64;
import io.github.nickji2019.kernelsymbolextractor.api.fact.AnalysisRequest;
import io.github.nickji2019.kernelsymbolextractor.api.fact.CombinedFactReport;
import io.github.nickji2019.kernelsymbolextractor.api.fact.FactQuery;
import io.github.nickji2019.kernelsymbolextractor.api.resource.Arm64Image;
import java.nio.ByteBuffer;
import io.github.nickji2019.kernelsymbolextractor.api.resource.KernelSource;
import io.github.nickji2019.kernelsymbolextractor.api.resource.PreparationOutcome;

import java.io.IOException;
import java.util.List;

/** Examples compiled by both sample builds. The application supplies the input bytes. */
public final class ImageQueries {
    /** Prevents instantiation of the image-query utility. */
    private ImageQueries() {}

    /**
     * Uses the deprecated preparation entry point to select one Image and reuse it across
     * two requests. For a known batch of facts, pass all queries to KernelExtractors.extract.
     */
    public static void inspectType(ByteBuffer source) throws IOException {
        var preparation = KernelResources.prepare(KernelSource.androidBoot(source));
        if (!(preparation instanceof PreparationOutcome.Ready ready)) {
            System.err.println(preparation);
            return;
        }
        try (var owner = ready.resources()) {
            var images =
                    owner.resources().stream()
                            .filter(Arm64Image.class::isInstance)
                            .map(Arm64Image.class::cast)
                            .collect(java.util.stream.Collectors.toList());
            if (images.size() != 1) {
                System.err.println(owner.attempts());
                return;
            }
            var image = images.get(0);
            var analyzer = KernelExtractors.analyzer();
            var size = FactQuery.typeSize("timespec64");
            var first = analyzer.analyzePrepared(AnalysisRequest.of(size), List.of(image));
            if (!(first instanceof ExtractionOutcome.Completed<CombinedFactReport> initial)) {
                System.err.println(first);
                return;
            }
            var answer = initial.report().result(size);
            if (!answer.usable()) {
                System.err.println(answer.state());
                return;
            }
            System.out.println(answer.candidates().get(0).value().value().toUnsignedString());
            var layout = FactQuery.structLayout("timespec64");
            var second = analyzer.analyzePrepared(AnalysisRequest.of(layout), List.of(image));
            if (second instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
                var details = done.report().result(layout);
                if (details.usable()) {
                    System.out.println(details.candidates().get(0).value());
                } else {
                    System.err.println(details.state());
                }
            } else {
                System.err.println(second);
            }
        }
    }

    /** Call while the owner of image is open. The example expects a synthetic smoke type. */
    public static void inspectObject(Arm64Image image, UInt64 textImageOffset) {
        var object = FactQuery.initializedObject("init_smoke", "smoke");
        var objectLayout = FactQuery.structLayout("smoke");
        var symbol = FactQuery.symbol("init_smoke", AddressSpace.TEXT_RELATIVE);
        var request = AnalysisRequest.of(objectLayout, symbol, object);
        var offsets = new java.util.IdentityHashMap<Arm64Image, UInt64>();
        offsets.put(image, textImageOffset);
        var outcome =
                KernelExtractors.analyzer()
                        .analyzePrepared(request, List.of(image), offsets, List.of());
        if (outcome instanceof ExtractionOutcome.Completed<CombinedFactReport> done) {
            var result = done.report().result(object);
            if (result.usable()) {
                var decoded = result.candidates().get(0).value();
                decoded.value().members().forEach(System.out::println);
            } else {
                System.err.println(result.state());
                result.supportingFacts().forEach(System.err::println);
            }
        } else {
            System.err.println(outcome);
        }
    }
}
