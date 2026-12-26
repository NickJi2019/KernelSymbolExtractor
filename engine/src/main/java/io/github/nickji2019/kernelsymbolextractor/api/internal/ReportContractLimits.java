/*
 * Defines shared resource and request limits for report contract validation.
 */

package io.github.nickji2019.kernelsymbolextractor.api.internal;

/** Version-owned limits for public report and request structures. */
public final class ReportContractLimits {
    public static final int FACTS = 1_024;
    public static final int PROBES_PER_FACT = 64;
    public static final int ROOT_ARTIFACTS = 32;
    public static final int CANDIDATES_PER_FACT = 256;
    public static final int PROVIDER_OBSERVATIONS = 65_536;
    public static final int PROVIDERS = 4;
    public static final int DIAGNOSTICS = 4_096;
    public static final int EVIDENCE_DEPENDENCIES = 256;
    public static final int EXPRESSION_DEPTH = 64;
    public static final int EXPRESSION_NODES = 4_096;
    public static final int BTF_NESTING_DEPTH = 64;

    /** Prevents construction of this stateless limits utility. */
    private ReportContractLimits() {}
}
