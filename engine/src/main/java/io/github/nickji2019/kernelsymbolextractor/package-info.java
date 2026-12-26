/**
 * Blocking entry points for extracting kernel facts from caller-selected byte sources and prepared
 * resources.
 *
 * <p>Use {@link io.github.nickji2019.kernelsymbolextractor.KernelExtractors} for convenience
 * extraction and scans, or {@link io.github.nickji2019.kernelsymbolextractor.KernelAnalyzer} when
 * preparing and selecting resource views explicitly. A blocking extraction owns resources it
 * prepares; callers using prepared views retain their {@link
 * io.github.nickji2019.kernelsymbolextractor.api.resource.PreparedResources} owner until analysis
 * returns.
 *
 * <p>Source selection, target identity, and address-coordinate declarations belong to the caller.
 * Reports preserve candidates, evidence, incomplete states, and terminal outcomes so callers can
 * make decisions from observed input rather than a library-wide support claim.
 */
package io.github.nickji2019.kernelsymbolextractor;
