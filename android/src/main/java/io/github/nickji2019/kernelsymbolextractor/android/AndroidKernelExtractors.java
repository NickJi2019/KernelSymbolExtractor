package io.github.nickji2019.kernelsymbolextractor.android;

import io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer;
import io.github.nickji2019.kernelsymbolextractor.KernelExtractors;
import io.github.nickji2019.kernelsymbolextractor.KernelScan;
import io.github.nickji2019.kernelsymbolextractor.android.internal.AndroidDecoderFactory;
import io.github.nickji2019.kernelsymbolextractor.api.*;

/** Android artifact entry to the shared blocking analyzer; Code capability joins here in D. */
public final class AndroidKernelExtractors {
    private AndroidKernelExtractors() {}

    public static KernelAnalyzer analyzer() { return KernelExtractors.analyzer(); }

    /** Blocks until the decoder, image lease, and record sink have all terminated. */
    public static ExtractionOutcome<CodeScanSummary> scanCode(CodeInput input,
            CodeRange range, KernelRecordSink sink) {
        return KernelScan.scanCodeInternal(input, range, sink, new AndroidDecoderFactory());
    }
}
